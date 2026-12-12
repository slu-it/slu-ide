package dev.sluide.cargo.versions

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.languageservers.FakeLanguageServers
import dev.sluide.languageservers.FakeServer
import dev.sluide.projectdata.ProjectDataStore
import javafx.application.Platform
import javafx.scene.Scene
import javafx.scene.layout.HBox
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The window's wiring of the crate version marks (ADR 0216): over a real code intelligence with real editors, the marks
 * of the cache show in `Cargo.toml` editors only, a check's refresh analyses every open manifest, and the contribution's
 * handle takes the source and the refresh away. Marks are overlays of a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class CrateHintsContributionUiTest {
    @TempDir
    lateinit var dir: Path

    private val root = HBox()
    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private val checks = CrateVersionChecks.forTests(BackgroundTasks.forTests())
    private val editors = mutableListOf<CodeEditor>()
    private val paths = mutableMapOf<CodeEditor, Path>()
    private val manifest = "[dependencies]\nitoa = \"0.4\"\nanyhow = \"0.1\"\n"

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(root, 900.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        fx {
            editors.forEach(CodeEditor::dispose)
            intelligence.close()
        }
        servers.close()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get(5, TimeUnit.SECONDS)

    private fun answer(crate: String): IndexAnswer {
        val bytes = javaClass.getResourceAsStream("/crates-index/$crate")!!.readAllBytes()
        return CratesIndex {
            IndexResponse(
                200,
                ByteArrayInputStream(bytes),
            )
        }.versions(listOf(crate)) { false }.getValue(crate)
    }

    private fun itoa() = answer("itoa")

    private fun intelligence(robot: FxRobot) {
        servers = FakeLanguageServers(emptyList(), dir, dispatch = Platform::runLater) { FakeServer() }
        val prompts = InstallPrompts(ProjectDataStore(dir.resolve("p"), dir.resolve("shared.json"), emptyList()))
        intelligence = fx { CodeIntelligence(servers.servers, prompts) { false } }
    }

    private fun contribute(): AutoCloseable =
        fx {
            CrateHintsContribution(checks).contribute(
                IntelligenceWindow(intelligence, { dir }, { paths.values.toList() }, {}, { null }, {}),
            )
        }

    private fun open(
        robot: FxRobot,
        name: String,
    ): CodeEditor {
        val file = dir.resolve(name).apply { parent.createDirectories() }.apply { writeText(manifest) }
        val services =
            WindowServices().apply {
                register(CodeEditorExtensions::class.java, CodeEditorExtensions().apply { add(intelligence) })
            }
        val editor = fx { CodeEditors.open(file, CoreHighlighters.toml, "#", null) }
        editors += editor
        paths[editor] = file
        robot.interact {
            root.children += editor.node
            editor.host =
                object : FileViewHost {
                    override fun openFile(file: Path) = false

                    override fun openWebPage(uri: URI) {}

                    override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
                }
        }
        return editor
    }

    private fun marks(editor: CodeEditor) = fx { editor.node.lookupAll(".diagnostic-information").size }

    private fun eventually(assertion: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (!assertion() && System.nanoTime() < deadline) Thread.sleep(50)
        assertTrue(assertion())
    }

    @Test
    fun `the cache's marks show in Cargo toml editors only`(robot: FxRobot) {
        intelligence(robot)
        checks.cache.put(mapOf("itoa" to itoa()))
        contribute()
        val other = open(robot, "Other.toml")
        val cargo = open(robot, "Cargo.toml")

        eventually { marks(cargo) > 0 }

        Thread.sleep(500) // nothing to wait for: the absence of a mark in the other editor
        assertEquals(0, marks(other))
    }

    @Test
    fun `a check's refresh analyses every open Cargo toml, not only the one it was started from`(robot: FxRobot) {
        intelligence(robot)
        // Only anyhow is cached at first: its mark says that the first analysis of an editor is done.
        checks.cache.put(mapOf("anyhow" to answer("anyhow")))
        contribute()
        val first = open(robot, "a/Cargo.toml")
        val second = open(robot, "b/Cargo.toml")
        val other = open(robot, "Other.toml")
        eventually { marks(first) == 1 && marks(second) == 1 }
        checks.cache.put(mapOf("itoa" to itoa()))

        robot.interact { checks.refresh(paths.getValue(first)) }

        eventually { marks(first) == 2 && marks(second) == 2 }
        assertEquals(0, marks(other))
    }

    @Test
    fun `closing the handle takes the source and the refresh away`(robot: FxRobot) {
        intelligence(robot)
        checks.cache.put(mapOf("itoa" to itoa()))
        val handle = contribute()
        val cargo = open(robot, "Cargo.toml")
        eventually { marks(cargo) > 0 }
        val analyses = AtomicInteger()
        fx {
            intelligence.addDiagnosticsSource(
                { true },
                "count",
                DiagnosticsSource {
                    _,
                    _,
                    _,
                    ->
                    emptyList<SourceDiagnostic>().also { analyses.incrementAndGet() }
                },
            )
        }

        fx { handle.close() }

        eventually { marks(cargo) == 0 && analyses.get() > 0 }
        val before = analyses.get()
        robot.interact { checks.refresh(paths.getValue(cargo)) }
        Thread.sleep(500) // nothing to wait for: the absence of one more analysis
        assertEquals(before, analyses.get(), "the refresh no longer re-analyses")
    }
}
