package dev.sluide.ide.codeintelligence

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.cargo.versions.CrateVersionChecks
import dev.sluide.cargo.versions.CratesIndex
import dev.sluide.cargo.versions.IndexResponse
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
import dev.sluide.editors.python.PythonFileViewer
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
import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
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
            root.top = MenuBar(codeMenu(intelligence, updates(), crateChecks, null))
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

    private val indexRequests = CopyOnWriteArrayList<URI>()
    private val release = CountDownLatch(1)

    private val crateChecks =
        CrateVersionChecks.forTests(
            BackgroundTasks.forTests(),
            CratesIndex { uri ->
                indexRequests += uri
                release.await(10, TimeUnit.SECONDS)
                IndexResponse(404, ByteArrayInputStream(ByteArray(0)))
            },
        )

    private fun menu(): Menu = fx { (root.top as MenuBar).menus.single() }

    private fun showing(robot: FxRobot) = robot.interact { menu().onShowing.handle(null) }

    private fun item(label: String) = menu().items.first { it.text == label }

    @Test
    fun `the menu is Code with Reformat, Minify and Sort Keys, Reformat on Shortcut+Alt+L`() {
        setUpAndWait()

        assertEquals("Code", menu().text)
        assertEquals(
            listOf(
                "Reformat File",
                "Minify File",
                "Sort Keys",
                null,
                "Update Downloaded Schemas",
                "Check Crate Versions",
            ),
            menu().items.map { it.text },
        )
        assertEquals(null, menu().items.last().accelerator, "no key")
        assertEquals(null, menu().items[4].accelerator, "no key")
        assertTrue(item(CHECK).isDisable, "disabled until the menu shows")
        assertEquals(REFORMAT_KEYS, menu().items[0].accelerator)
    }

    private fun checkEnabledFor(
        robot: FxRobot,
        name: String,
    ): Boolean {
        setUp(robot, name, "[dependencies]\n")
        showing(robot)
        return !item(CHECK).isDisable
    }

    @Test
    fun `Check Crate Versions is enabled for a focused Cargo toml`(robot: FxRobot) {
        assertTrue(checkEnabledFor(robot, "Cargo.toml"))
    }

    @Test
    fun `Check Crate Versions is disabled for a focused cargo toml in lower case`(robot: FxRobot) {
        assertFalse(checkEnabledFor(robot, "cargo.toml"))
    }

    @Test
    fun `Check Crate Versions is disabled for another toml file`(robot: FxRobot) {
        assertFalse(checkEnabledFor(robot, "Other.toml"))
    }

    @Test
    fun `firing Check Crate Versions starts no check for another file or without a focused editor`(robot: FxRobot) {
        setUp(robot, "Other.toml", "[dependencies]\nitoa = \"0.4\"\n")
        robot.interact { item(CHECK).fire() }
        robot.interact { elsewhere.requestFocus() }
        robot.interact { item(CHECK).fire() }

        // The fake index would be asked at once; nothing to wait for but its absence.
        Thread.sleep(300)
        assertEquals(emptyList<URI>(), indexRequests.toList())
    }

    @Test
    fun `Check Crate Versions is disabled without a focused editor and while a check runs`(robot: FxRobot) {
        val area = setUp(robot, "Cargo.toml", "[dependencies]\n", focus = false)
        showing(robot)
        assertTrue(item(CHECK).isDisable, "no focused editor")

        robot.interact { area.requestFocus() }
        showing(robot)
        assertFalse(item(CHECK).isDisable, "a focused Cargo.toml")

        robot.interact { crateChecks.start(dir.resolve("Cargo.toml"), "[dependencies]\nitoa = \"0.4\"\n") }
        try {
            showing(robot)
            assertTrue(item(CHECK).isDisable, "a check runs")
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `Check Crate Versions checks the crates of the focused editor's unsaved text`(robot: FxRobot) {
        val area = setUp(robot, "Cargo.toml", "[dependencies]\n")
        release.countDown()
        robot.interact { area.replaceText("[dependencies]\nitoa = \"0.4\"\n") }

        showing(robot)
        robot.interact { item(CHECK).fire() }

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (indexRequests.isEmpty() && System.nanoTime() < deadline) WaitForAsyncUtils.waitForFxEvents()
        assertEquals(listOf("https://index.crates.io/it/oa/itoa"), indexRequests.map { it.toString() })
    }

    private fun setUpAndWait() {
        // No editor is needed to read the items.
        servers = FakeLanguageServers(emptyList(), dir, dispatch = Platform::runLater) { FakeServer() }
        val prompts = InstallPrompts(ProjectDataStore(dir.resolve("p"), dir.resolve("shared.json"), emptyList()))
        intelligence = fx { CodeIntelligence(servers.servers, prompts) { false } }
        fx { root.top = MenuBar(codeMenu(intelligence, updates(), crateChecks, null)) }
    }

    @Test
    fun `without a focused editor all items are disabled while showing and enabled after hide`(robot: FxRobot) {
        setUp(robot, "a.json", "{\"a\":1}", focus = false)

        showing(robot)
        assertTrue(menu().items.take(3).all { it.isDisable }, "disabled while showing")
        assertFalse(item("Update Downloaded Schemas").isDisable, "the update needs no editor")

        robot.interact { menu().onHidden.handle(null) }
        assertTrue(
            menu().items.filter { it.text != CHECK }.none { it.isDisable },
            "enabled again so that the accelerator runs",
        )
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

    private companion object {
        const val CHECK = "Check Crate Versions"
    }
}
