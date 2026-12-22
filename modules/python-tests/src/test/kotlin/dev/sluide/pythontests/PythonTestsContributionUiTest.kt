package dev.sluide.pythontests

import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.languageservers.FakeLanguageServers
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestEvent
import dev.sluide.testruns.TestOutputParser
import dev.sluide.testruns.TestRunAction
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testruns.editor.RUN_MARK_STYLE_CLASS
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.ContextMenu
import javafx.scene.control.Tooltip
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.PickResult
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A test file without any Python project: it runs with `python3`. Name lines 0, 4, 5 and 9. */
private val TEXT =
    """
    def test_total():
        assert True


    class TestCart:
        def test_add(self):
            assert True


    if __name__ == "__main__":
        pass
    """.trimIndent() + "\n"

/**
 * The window's wiring of the Python editors' test runs (ADR 0218) over a real code intelligence without any server, a
 * real code view, `PythonTests` and `PythonTestLauncher`, the Tests tab and the terminals faked. A scene is needed: the
 * ▶ are gutter nodes, the click is event routing past the text area, the menu a shown `ContextMenu`, and the delay
 * before a new scan and the answers run on the FX thread.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PythonTestsContributionUiTest {
    @TempDir
    lateinit var dir: Path

    private val root = StackPane()
    private lateinit var servers: FakeLanguageServers
    private lateinit var intelligence: CodeIntelligence
    private var codeEditor: CodeEditor? = null
    private var contribution: AutoCloseable? = null

    /** The runs for the Tests tab, and the terminal commands. */
    private val runs = CopyOnWriteArrayList<Pair<String, SourceSide?>>()
    private val terminals = CopyOnWriteArrayList<String>()

    /** How often the window was asked for its project folder: twice per scan, by the two predicates. */
    private val folderAsked = AtomicInteger()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(root, 700.0, 600.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        fx {
            Window
                .getWindows()
                .filterIsInstance<ContextMenu>()
                .toList()
                .forEach { it.hide() }
            codeEditor?.dispose()
            contribution?.close()
            intelligence.close()
        }
        servers.close()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get(5, TimeUnit.SECONDS)

    private fun eventually(
        what: () -> String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(50)
        assertTrue(condition(), what())
    }

    /**
     * Opens [name] below the folder in a code view extended by the intelligence and the contribution, as the window does,
     * with [projectFolder] below the folder as the window's project.
     */
    private fun open(
        robot: FxRobot,
        name: String = "test_cart.py",
        projectFolder: String = "",
    ): ExtensibleCodeEditor {
        val project = dir.resolve(projectFolder).createDirectories()
        val file = dir.resolve(name).createParentDirectories().apply { writeText(TEXT) }
        servers = FakeLanguageServers(emptyList(), dir)
        val prompts = InstallPrompts(ProjectDataStore(dir.resolve("p"), dir.resolve("shared.json"), emptyList()))
        intelligence = fx { CodeIntelligence(servers.servers, prompts) { false } }
        val tests =
            PythonTests({ dir.resolve("runner.py") }, { _, _, _ -> SilentParser }, { _, _ -> }).apply {
                this.projectFolder = {
                    folderAsked.incrementAndGet()
                    project
                }
                sideOf = { SourceSide.LEFT }
                runInTerminal = { _, name, command -> terminals += "$name: $command" }
            }
        val contributed = mutableListOf<CodeEditorExtension>()
        contribution =
            fx {
                PythonTestsContribution(tests, PythonTestLauncher(WindowLaunches(tests), targets()))
                    .contribute(
                        IntelligenceWindow(
                            intelligence,
                            { project },
                            { emptyList() },
                            {},
                            { null },
                            { contributed += it },
                        ),
                    )
            }
        var extended: ExtensibleCodeEditor? = null
        val capture =
            CodeEditorExtension {
                extended = it
                null
            }
        val services =
            WindowServices().apply {
                register(
                    CodeEditorExtensions::class.java,
                    CodeEditorExtensions().apply { (listOf(capture, intelligence) + contributed).forEach(::add) },
                )
            }
        val editor = fx { CodeEditors.open(file, CoreHighlighters.python, "#", null) }
        codeEditor = editor
        robot.interact {
            root.children.setAll(editor.node)
            editor.host =
                object : FileViewHost {
                    override fun openFile(file: Path) = false

                    override fun openWebPage(uri: URI) {}

                    override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
                }
        }
        return checkNotNull(extended) { "the editor was not extended" }
    }

    private fun targets() =
        object : PythonLaunchTargets {
            override fun run(
                request: TestRunRequest,
                fromSide: SourceSide?,
            ) {
                runs += request.label to fromSide
            }

            override fun showNotice(
                text: String,
                actions: List<TestRunAction>,
                fromSide: SourceSide?,
            ) {
                runs += text to fromSide
            }

            override fun clearNotice() {}

            override fun askToSaveUnder(
                root: Path,
                verb: String,
            ) = true
        }

    private object SilentParser : TestOutputParser {
        override fun line(line: String): List<TestEvent> = emptyList()

        override fun ended(exitCode: Int): List<TestEvent> = emptyList()
    }

    private fun icons(): List<Node> =
        fx {
            codeEditor
                ?.node
                ?.lookupAll(".$RUN_MARK_STYLE_CLASS")
                ?.filter { it.scene != null && it.isVisible }
                .orEmpty()
        }

    private fun label(icon: Node) = (icon.properties["javafx.scene.control.Tooltip"] as Tooltip).text

    /** The tooltips of the painted ▶, from the top. */
    private fun labels() = fx { icons().sortedBy { it.localToScreen(it.boundsInLocal).centerY }.map(::label) }

    private val all =
        listOf("Run Test test_total", "Run Tests in Class TestCart", "Run Test test_add", "Run test_cart.py")

    @Test
    fun `a test file shows its play marks without a server, and a click runs from the editor's side`(robot: FxRobot) {
        open(robot)
        eventually({ "the marks: ${labels()}" }) { labels() == all }

        click(robot, fx { icons().single { label(it) == "Run Test test_add" } })

        eventually({ "launched" }) { runs.isNotEmpty() }
        assertEquals(listOf("pytest test_cart.py::TestCart::test_add" to SourceSide.LEFT), runs.toList())
    }

    @Test
    fun `the context menu runs the tests of the file and its main block`(robot: FxRobot) {
        val editor = open(robot)
        eventually({ "the marks: ${labels()}" }) { labels() == all }

        val menu = menuAt(editor, 1)
        robot.interact { menu.single { it.text == "Run Tests in File" }.fire() }
        eventually({ "the file's run" }) { runs.isNotEmpty() }
        robot.interact { menu.single { it.text == "Run test_cart.py" }.fire() }
        eventually({ "the script's terminal" }) { terminals.isNotEmpty() }

        assertEquals(listOf("pytest test_cart.py" to SourceSide.LEFT), runs.toList())
        assertTrue(terminals.single().startsWith("Run test_cart.py: "), "$terminals")
        assertTrue("test_cart.py" in terminals.single().substringAfter(": "), "$terminals")
    }

    @Test
    fun `a script pytest does not collect shows only its main block`(robot: FxRobot) {
        val editor = open(robot, "cart.py")

        eventually({ "the main mark: ${labels()}" }) { labels() == listOf("Run cart.py") }

        assertEquals(listOf("Run cart.py"), runItems(editor))
    }

    @ParameterizedTest(name = "{0} in the project {1}")
    @CsvSource(
        // In a virtual environment, and outside the project folder.
        "env/test_cart.py, ''",
        "test_cart.py, project",
    )
    fun `a file that is not the project's own offers nothing`(
        name: String,
        projectFolder: String,
        robot: FxRobot,
    ) {
        dir
            .resolve("env")
            .createDirectories()
            .resolve("pyvenv.cfg")
            .writeText("home = /usr/bin\n")

        val editor = open(robot, name, projectFolder)

        // No signal for marks that must not come: a scan would have answered long before this.
        Thread.sleep(800)
        assertEquals(emptyList(), labels())
        assertEquals(emptyList(), runItems(editor))
    }

    @Test
    fun `an unsaved new test gets its play mark, none once the contribution is closed`(robot: FxRobot) {
        val editor = open(robot)
        eventually({ "the marks: ${labels()}" }) { labels() == all }

        append(robot, editor, "def test_new():\n    pass\n")

        eventually({ "the new test's mark: ${labels()}" }) { labels() == all + "Run Test test_new" }

        fx { checkNotNull(contribution).close() }
        append(robot, editor, "def test_late():\n    pass\n")
        // No signal for a scan that must not come: it would follow the change after SCAN_DELAY (300 ms).
        Thread.sleep(800)

        assertEquals(all + "Run Test test_new", labels())
    }

    /** The texts of the line's menu items that run something (separators have no text). */
    private fun runItems(editor: ExtensibleCodeEditor) =
        menuAt(editor, 1).mapNotNull { it.text }.filter { it.startsWith("Run") }

    @Test
    fun `two changes within the pause scan once`(robot: FxRobot) {
        val editor = open(robot)
        eventually({ "the marks: ${labels()}" }) { labels() == all }
        val before = folderAsked.get()

        append(robot, editor, "def test_one():\n    pass\n")
        append(robot, editor, "def test_two():\n    pass\n")
        eventually({ "both new marks: ${labels()}" }) { labels() == all + "Run Test test_one" + "Run Test test_two" }
        // No signal for a scan that must not come: the first change's pause, were it still running, ends within this.
        Thread.sleep(600)

        assertEquals(before + 2, folderAsked.get(), "one scan")
    }

    private fun append(
        robot: FxRobot,
        editor: ExtensibleCodeEditor,
        text: String,
    ) = robot.interact {
        val end = editor.text.length
        editor.applyEdits(listOf(OffsetEdit(end, end, text)))
    }

    /** The items of the context menu opened with the caret on [line]. */
    private fun menuAt(
        editor: ExtensibleCodeEditor,
        line: Int,
    ) = fx {
        val area = checkNotNull(codeEditor?.node?.lookup(".styled-text-area"))
        editor.moveCaret(
            editor.text
                .lines()
                .take(line)
                .sumOf { it.length + 1 },
        )
        val screen = area.localToScreen(5.0, 5.0)
        Event.fireEvent(
            area,
            ContextMenuEvent(
                ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                5.0,
                5.0,
                screen.x,
                screen.y,
                true,
                PickResult(area, 5.0, 5.0),
            ),
        )
        Window
            .getWindows()
            .filterIsInstance<ContextMenu>()
            .single { it.isShowing }
            .items
            .toList()
    }

    /** Clicks [node] as a pointer does: pressed, released, clicked, at its centre. */
    private fun click(
        robot: FxRobot,
        node: Node,
    ) {
        robot.interact {
            val bounds = node.localToScreen(node.boundsInLocal)
            val scene = node.localToScene(node.boundsInLocal)
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                Event.fireEvent(
                    node,
                    MouseEvent(
                        type,
                        scene.centerX,
                        scene.centerY,
                        bounds.centerX,
                        bounds.centerY,
                        MouseButton.PRIMARY,
                        1,
                        false,
                        false,
                        false,
                        false,
                        true,
                        false,
                        false,
                        true,
                        false,
                        true,
                        null,
                    ),
                )
            }
        }
    }
}
