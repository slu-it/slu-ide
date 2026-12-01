package dev.sluide.ide.codeintelligence

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.intelligence.REFORMAT_KEYS
import dev.sluide.editors.jsonyaml.schema.SchemaTestRefs
import dev.sluide.editors.jsonyaml.schema.SchemaUpdates
import dev.sluide.editors.jsonyaml.schema.testJsonFormatSource
import dev.sluide.editors.jsonyaml.schema.testJsonSchemas
import dev.sluide.editors.jsonyaml.schema.testYamlFormatSource
import dev.sluide.fileviewers.languages.PythonFileViewer
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.languageservers.FakeLanguageServers
import dev.sluide.languageservers.FakeServer
import dev.sluide.projectdata.ProjectDataStore
import javafx.application.Platform
import javafx.scene.Scene
import javafx.scene.control.Menu
import javafx.scene.control.MenuBar
import javafx.scene.control.TextField
import javafx.scene.layout.BorderPane
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Code menu (ADR 0198) over an editor with the real JSON and YAML format sources: what its items say and when
 * they are disabled, and that Reformat File acts on the focused editor. A scene is needed for the focus. The editors
 * are the Python viewer's, opened on a `.json` or `.yaml` file: the format sources apply by file name.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class CodeMenuUiTest {
    @TempDir
    lateinit var dir: Path

    private val root = BorderPane()
    private val elsewhere by lazy(LazyThreadSafetyMode.NONE) { TextField() }
    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private var view: FileView? = null

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(root, 600.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        fx {
            view?.dispose()
            intelligence.close()
        }
        servers.close()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get(5, TimeUnit.SECONDS)

    private fun setUp(
        robot: FxRobot,
        name: String,
        text: String,
        focus: Boolean = true,
    ): CodeArea {
        servers = FakeLanguageServers(emptyList(), dir, dispatch = Platform::runLater) { FakeServer() }
        val prompts = InstallPrompts(ProjectDataStore(dir.resolve("p"), dir.resolve("shared.json"), emptyList()))
        intelligence = fx { CodeIntelligence(servers.servers, prompts) { false } }
        fx {
            intelligence.addFormatSource({ it.toString().endsWith(".json") }, testJsonFormatSource)
            intelligence.addFormatSource({ it.toString().endsWith(".yaml") }, testYamlFormatSource)
        }
        val file = dir.resolve(name).apply { writeText(text) }
        val services =
            WindowServices().apply {
                register(
                    CodeEditorExtensions::class.java,
                    CodeEditorExtensions().apply { add(intelligence) },
                )
            }
        val opened = fx { PythonFileViewer().open(file) }
        view = opened
        robot.interact {
            root.top = MenuBar(codeMenu(intelligence, updates(), null))
            root.bottom = elsewhere
            root.center = opened.node
            opened.host =
                object : FileViewHost {
                    override fun openFile(file: Path) = false

                    override fun openWebPage(uri: URI) {}

                    override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
                }
        }
        val area = fx { checkNotNull(opened.node.lookup(".styled-text-area")) as CodeArea }
        robot.interact { if (focus) area.requestFocus() else elsewhere.requestFocus() }
        return area
    }

    private fun updates() =
        SchemaUpdates(
            testJsonSchemas(SchemaStore(dir.resolve("schemas")), SchemaTestRefs.copies()),
            BackgroundTasks.forTests(),
        )

    private fun menu(): Menu = fx { (root.top as MenuBar).menus.single() }

    private fun showing(robot: FxRobot) = robot.interact { menu().onShowing.handle(null) }

    private fun item(label: String) = menu().items.first { it.text == label }

    @Test
    fun `the menu is Code with Reformat, Minify and Sort Keys, Reformat on Shortcut+Alt+L`() {
        setUpAndWait()

        assertEquals("Code", menu().text)
        assertEquals(
            listOf("Reformat File", "Minify File", "Sort Keys", null, "Update Downloaded Schemas"),
            menu().items.map { it.text },
        )
        assertEquals(null, menu().items.last().accelerator, "no key")
        assertEquals(REFORMAT_KEYS, menu().items[0].accelerator)
    }

    private fun setUpAndWait() {
        // No editor is needed to read the items.
        servers = FakeLanguageServers(emptyList(), dir, dispatch = Platform::runLater) { FakeServer() }
        val prompts = InstallPrompts(ProjectDataStore(dir.resolve("p"), dir.resolve("shared.json"), emptyList()))
        intelligence = fx { CodeIntelligence(servers.servers, prompts) { false } }
        fx { root.top = MenuBar(codeMenu(intelligence, updates(), null)) }
    }

    @Test
    fun `without a focused editor all items are disabled while showing and enabled after hide`(robot: FxRobot) {
        setUp(robot, "a.json", "{\"a\":1}", focus = false)

        showing(robot)
        assertTrue(menu().items.take(3).all { it.isDisable }, "disabled while showing")
        assertFalse(item("Update Downloaded Schemas").isDisable, "the update needs no editor")

        robot.interact { menu().onHidden.handle(null) }
        assertTrue(menu().items.none { it.isDisable }, "enabled again so that the accelerator runs")
    }

    @Test
    fun `in a YAML editor Minify is disabled and Reformat enabled`(robot: FxRobot) {
        setUp(robot, "a.yaml", "a:   1\n")

        showing(robot)

        assertFalse(item("Reformat File").isDisable)
        assertTrue(item("Minify File").isDisable)
    }

    @Test
    fun `with a selection in a JSON editor the labels name the selection`(robot: FxRobot) {
        val area = setUp(robot, "a.json", "{\"b\":1,\"a\":2}")
        robot.interact { area.selectRange(0, 3) }

        showing(robot)

        assertEquals(
            listOf("Reformat Selection", "Minify Selection", "Sort Keys in Selection"),
            menu().items.take(3).map { it.text },
        )
    }

    @Test
    fun `Reformat File formats the focused JSON editor`(robot: FxRobot) {
        val area = setUp(robot, "a.json", "{\"a\":1}")

        showing(robot)
        robot.interact { item("Reformat File").fire() }

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (fx { area.text } != "{\n    \"a\": 1\n}" && System.nanoTime() < deadline) {
            WaitForAsyncUtils.waitForFxEvents()
        }
        assertEquals("{\n    \"a\": 1\n}", fx { area.text })
    }
}
