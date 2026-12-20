package dev.sluide.rusttests

import dev.sluide.cargo.session.CargoLoad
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
import dev.sluide.languageservers.LanguageServerSpec
import dev.sluide.languageservers.ServerCommand
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.rusttests.editor.CHANGE_DELAY
import dev.sluide.rusttests.editor.PLAY_STYLE_CLASS
import dev.sluide.rusttests.editor.RUN_TESTS_IN_FILE
import dev.sluide.rusttests.editor.ReplayedRunnables
import dev.sluide.rusttests.editor.openedText
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRunAction
import dev.sluide.testruns.TestRunRequest
import javafx.application.Platform
import javafx.event.Event
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.control.ContextMenu
import javafx.scene.control.Tooltip
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.PickResult
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color
import javafx.scene.shape.Polygon
import javafx.stage.Stage
import javafx.stage.Window
import javafx.util.Duration
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The window's wiring of the Rust editors' test runs (ADR 0217) over a real code intelligence and a real code view,
 * rust-analyzer replaying `runnables-early.jsonl` (an answer from before the load first, then lib.rs complete, then
 * after 3 lines inserted at line 1), `runnables-startup.jsonl` (a file open as it starts) or `runnables-reload.jsonl` (a
 * Cargo.toml change renames the binary), holding its answers where a test lets them go: the ▶ painted on the name lines,
 * kept by line after an edit and moved with the next answer, the request in flight cancelled by a change, one request
 * after changes within the pause, asked again once a reload made the server quiescent, a ▶ click, the context menu, and the contribution's handle. A scene is needed: the ▶ are gutter nodes, the
 * click is event routing past the text area, the menu a shown `ContextMenu`.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class RustTestsContributionUiTest {
    @TempDir
    lateinit var dir: Path

    private val root = StackPane()
    private lateinit var servers: FakeLanguageServers
    private lateinit var replayed: ReplayedRunnables

    /** The recording rust-analyzer replays. */
    private var replaying = "runnables-early"
    private lateinit var intelligence: CodeIntelligence
    private var codeEditor: CodeEditor? = null

    /** The name lines of lib.rs's ▶ as recorded (L214), and after 3 lines were inserted at line 1 (L239). */
    private val marked = listOf(1, 3, 15, 26, 31, 36, 42, 46, 50, 56, 61, 67, 74, 80)
    private val markedAfterInsert = listOf(4, 6, 18, 29, 34, 39, 45, 49, 53, 59, 64, 70, 77, 83)

    /** What the launcher was asked to launch: a path, or a file and a runnable's name. */
    private val launched = CopyOnWriteArrayList<String>()
    private val runs = CopyOnWriteArrayList<SourceSide?>()

    private val request =
        Path.of("/w").let { folder ->
            TestRunRequest(
                "cargo test",
                folder,
                "cargo test",
                emptyMap(),
                folder,
                { error("unused") },
                null,
                null,
                { null },
            )
        }

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(root, 700.0, 1000.0)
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
            intelligence.close()
        }
        servers.close()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get(5, TimeUnit.SECONDS)

    /** rust-analyzer as the test sees it: serves `.rs` files, never runs a process. */
    private object RustAnalyzer : LanguageServerSpec {
        override val id = "rust-analyzer"
        override val name = "rust-analyzer"

        override fun matches(file: Path) = file.fileName.toString().endsWith(".rs")

        override fun languageId(file: Path) = "rust"

        override fun command() = ServerCommand(Path.of("rust-analyzer"))
    }

    private fun launcher(): RustTestLauncher =
        RustTestLauncher(
            object : Launches {
                override fun projectFolder() = dir

                override fun launchFor(
                    path: Path,
                    reload: Boolean,
                    done: (RustTestLaunch) -> Unit,
                ) {
                    launched += "${dir.relativize(path)}"
                    done(RustTestLaunch.Tests(request))
                }

                override fun launchFor(
                    file: Path,
                    runnable: RustRunnable,
                    reload: Boolean,
                    done: (RustTestLaunch) -> Unit,
                ) {
                    launched += "${dir.relativize(file)} ${runnable.name}"
                    done(RustTestLaunch.Tests(request))
                }
            },
            object : LaunchTargets {
                override fun run(
                    request: TestRunRequest,
                    fromSide: SourceSide?,
                ) {
                    runs += fromSide
                }

                override fun showNotice(
                    text: String,
                    actions: List<TestRunAction>,
                    fromSide: SourceSide?,
                ) {}

                override fun runInTerminal(
                    folder: Path,
                    name: String,
                    command: String,
                ) {}

                override fun askToSaveUnder(
                    root: Path,
                    verb: String,
                ) = true

                override fun reviewTrust() {}

                override fun forgetToolchain() {}
            },
        )

    private fun rustTests(): RustTests =
        RustTests(
            object : CargoStates {
                override fun state(root: Path) = CargoLoad.NotLoaded

                override fun load(root: Path) {}

                override fun onChange(listener: () -> Unit) = AutoCloseable {}
            },
            { null },
            { _, _ -> },
        ).apply {
            projectFolder = { dir }
            sideOf = { SourceSide.LEFT }
        }

    /** The contribution's editor extension, once it contributed. */
    private val contributed = mutableListOf<CodeEditorExtension>()

    /** Builds the window's code intelligence and contributes; the contribution's handle. */
    private fun contribute(
        holding: Boolean = false,
        recording: String = "runnables-early",
    ): AutoCloseable {
        replaying = recording
        servers =
            FakeLanguageServers(listOf(RustAnalyzer), dir, dispatch = Platform::runLater) {
                ReplayedRunnables(recording, dir).also {
                    it.holding = holding
                    replayed = it
                }
            }
        val prompts = InstallPrompts(ProjectDataStore(dir.resolve("p"), dir.resolve("shared.json"), emptyList()))
        intelligence = fx { CodeIntelligence(servers.servers, prompts) { false } }
        return fx {
            RustTestsContribution(rustTests(), launcher()).contribute(
                IntelligenceWindow(intelligence, { dir }, { emptyList() }, {}, { null }, { contributed += it }),
            )
        }
    }

    /**
     * [name] below the folder in a code view extended as the window does, as the replayed recording opened it unless
     * [text] is given; its extensible editor.
     */
    private fun open(
        robot: FxRobot,
        name: String = "demo/src/lib.rs",
        text: String? = null,
    ): ExtensibleCodeEditor {
        dir.resolve("demo/src").createDirectories()
        dir.resolve("demo/Cargo.toml").writeText("[package]\nname = \"demo\"\n")
        val file = dir.resolve(name).apply { writeText(text ?: openedText(replaying, name)) }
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
        val editor = fx { CodeEditors.open(file, CoreHighlighters.rust, "//", null) }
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

    private fun icons(): List<Node> =
        fx {
            codeEditor
                ?.node
                ?.lookupAll(".$PLAY_STYLE_CLASS")
                ?.toList()
                .orEmpty()
        }

    /** The line whose row shows [icon], by where it is painted. */
    private fun lineOf(
        editor: ExtensibleCodeEditor,
        icon: Node,
    ): Int {
        val text = editor.text
        val starts = listOf(0) + text.indices.filter { text[it] == '\n' }.map { it + 1 }
        val y = icon.localToScreen(icon.boundsInLocal).centerY
        return editor.shownLines.first { line ->
            val bounds = checkNotNull(editor.screenBounds(starts[line]))
            y >= bounds.minY && y <= bounds.maxY
        }
    }

    /** The lines whose row shows a ▶. */
    private fun iconLines(editor: ExtensibleCodeEditor): List<Int> =
        fx { icons().filter { it.isVisible && it.scene != null }.map { lineOf(editor, it) }.sorted() }

    /** The lines of [lines] the editor shows. */
    private fun shown(
        editor: ExtensibleCodeEditor,
        lines: List<Int>,
    ) = fx { lines.filter { it in editor.shownLines } }

    private fun eventually(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(50)
        assertTrue(condition(), what)
    }

    /** The tooltip of the ▶ on [line], null without one. */
    private fun labelOn(
        editor: ExtensibleCodeEditor,
        line: Int,
    ): String? =
        fx {
            icons()
                .firstOrNull { it.scene != null && lineOf(editor, it) == line }
                ?.let { (it.properties["javafx.scene.control.Tooltip"] as? Tooltip)?.text }
        }

    /** Inserts three lines at line 1, as recorded (runnables-early.jsonl L231). */
    private fun insertLines(
        robot: FxRobot,
        editor: ExtensibleCodeEditor,
    ) = robot.interact {
        val lineOne = editor.text.indexOf('\n') + 1
        editor.applyEdits(listOf(OffsetEdit(lineOne, lineOne, "// one\n// two\n// three\n")))
    }

    @Test
    fun `the play marks show on the name lines, stay by line after an edit, move with the next answer`(robot: FxRobot) {
        contribute(holding = true)
        val editor = open(robot)
        replayed.release() // from before the load (L24): asked again after 1 s
        replayed.release() // complete (L214)

        eventually("the marks of the complete answer") { iconLines(editor) == shown(editor, marked) }
        assertTrue(shown(editor, marked).size > 5, "the view shows most of them")

        insertLines(robot, editor)
        eventually("asked after the pause") { replayed.held.isNotEmpty() }
        assertEquals(shown(editor, marked), iconLines(editor), "the last answer's marks by line until the next answer")

        replayed.release() // after the change (L239)
        eventually("the marks of the answer after the edit") { iconLines(editor) == shown(editor, markedAfterInsert) }
    }

    @Test
    fun `a file open as rust-analyzer starts gets its marks, asked once its didOpen reached the server`(
        robot: FxRobot,
    ) {
        contribute(recording = "runnables-startup")
        // The server starts for this editor: Running reaches the feature before the session opens the file on it.
        val editor = open(robot)

        eventually("the marks of the answer after the didOpen (L240)") { iconLines(editor) == shown(editor, marked) }
        assertEquals(0, replayed.errors.get(), "no request before the didOpen (answered \"file not found\", L21)")
    }

    @Test
    fun `once a reload made rust-analyzer quiescent it is asked again, the binary's mark then runs its new name`(
        robot: FxRobot,
    ) {
        contribute(recording = "runnables-reload")
        val editor = open(robot, "demo/src/main.rs")
        eventually("the binary under its name before the reload (L223)") { labelOn(editor, 0) == "Run demo" }

        // Not quiescent (L226), then quiescent (L387); while it reloads, it still answers with the old name (L237).
        replayed.reload()

        eventually("the binary under its name after the reload (L396)") { labelOn(editor, 0) == "Run renamed" }
    }

    @Test
    fun `a change cancels the request in flight, whose answer then shows nothing`(robot: FxRobot) {
        contribute(holding = true)
        val editor = open(robot)
        replayed.release() // from before the load (L24): asked again after 1 s
        eventually("asked again") { replayed.held.isNotEmpty() }
        val inFlight = replayed.held.peek()

        insertLines(robot, editor)
        eventually("rust-analyzer told to cancel") { inFlight.cancelled }
        replayed.release() // the complete answer for the text before the change (L214)
        eventually("asked after the pause") { replayed.held.isNotEmpty() }
        assertEquals(emptyList(), iconLines(editor), "nothing from the answer to the text before")

        replayed.release() // after the change (L239)
        eventually("the marks of the answer after the edit") { iconLines(editor) == shown(editor, markedAfterInsert) }
    }

    @Test
    fun `two changes within the pause ask once`(robot: FxRobot) {
        contribute()
        val editor = open(robot)
        eventually("the marks of the complete answer") { iconLines(editor) == shown(editor, marked) }
        val before = replayed.requests.get()

        insertLines(robot, editor)
        insertLines(robot, editor)
        eventually("asked after the pause") { replayed.requests.get() > before }
        // No signal for a request that must not come: the first change's pause, were it still running, ends within this.
        Thread.sleep(CHANGE_DELAY.inWholeMilliseconds + 200)

        assertEquals(before + 1, replayed.requests.get())
    }

    @Test
    fun `a play mark is drawn as the Compose file's run mark, a green triangle of 7 by 9 px in a 14 px box`(
        robot: FxRobot,
    ) {
        contribute()
        val editor = open(robot)
        eventually("the marks") { iconLines(editor).isNotEmpty() }

        val icon = fx { icons().first() }
        val triangle = fx { (icon as? Parent)?.childrenUnmodifiable?.singleOrNull() as? Polygon }

        assertNotNull(triangle, "a triangle drawn, not a glyph: ${icon.javaClass.simpleName}")
        assertEquals(listOf(14.0, 14.0), fx { listOf(icon.layoutBounds.width, icon.layoutBounds.height) })
        assertEquals(listOf(7.0, 9.0), fx { listOf(triangle.layoutBounds.width, triangle.layoutBounds.height) })
        assertEquals(Color.web("#2e8b57"), fx { triangle.fill })
    }

    @Test
    fun `a play mark shows its label, and a click runs it from the editor's side and leaves the caret`(robot: FxRobot) {
        contribute()
        val editor = open(robot)
        eventually("the marks") { iconLines(editor).isNotEmpty() }
        val caret = fx { editor.caretOffset }
        // The doc test of add_one, its name on line 3 (runnables-early.jsonl L214).
        val addOne = fx { icons().first { lineOf(editor, it) == 3 } }

        click(robot, addOne, MouseButton.SECONDARY)
        assertEquals(emptyList(), launched, "only the primary button runs")
        click(robot, addOne)

        assertEquals(listOf("demo/src/lib.rs add_one"), launched)
        assertEquals(listOf<SourceSide?>(SourceSide.LEFT), runs)
        assertEquals(caret, fx { editor.caretOffset })
        val tooltip = fx { addOne.properties["javafx.scene.control.Tooltip"] as Tooltip }
        assertEquals("Run Doc Test add_one", tooltip.text)
        assertEquals(Duration.millis(300.0), tooltip.showDelay)
        assertEquals(Cursor.HAND, addOne.cursor)
    }

    @Test
    fun `the context menu of a line in a test offers the test first, then Run Tests in File once`(robot: FxRobot) {
        contribute()
        val editor = open(robot)
        eventually("the marks") { iconLines(editor).isNotEmpty() }
        val line = fx { editor.text.lines().indexOfFirst { "fn it_works" in it } }

        val menu = menuAt(editor, line)
        val items = menu.map { it.text }

        val test = items.indexOf("Run Test it_works")
        assertTrue(test >= 0, "$items")
        assertEquals(test + 1, items.indexOf(RUN_TESTS_IN_FILE))
        assertEquals(1, items.count { it == RUN_TESTS_IN_FILE })
        robot.interact { menu.first { it.text == RUN_TESTS_IN_FILE }.fire() }
        assertEquals(listOf("demo/src/lib.rs"), launched)
        assertEquals(listOf<SourceSide?>(SourceSide.LEFT), runs, "from the editor's side")
    }

    @Test
    fun `the context menu of a Rust file outside a Cargo package offers no Run Tests in File`(robot: FxRobot) {
        contribute()
        val editor = open(robot, "stray.rs", "fn main() {}\n")

        assertEquals(emptyList(), menuAt(editor, 0).filter { it.text == RUN_TESTS_IN_FILE }.map { it.text })
    }

    @Test
    fun `closing the contribution's handle takes the play marks away`(robot: FxRobot) {
        val handle = contribute()
        val editor = open(robot)
        eventually("the marks") { iconLines(editor).isNotEmpty() }

        fx { handle.close() }

        eventually("no marks") { iconLines(editor).isEmpty() }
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

    /** Clicks [node] with [button] as a pointer does: pressed, released, clicked, at its centre. */
    private fun click(
        robot: FxRobot,
        node: Node,
        button: MouseButton = MouseButton.PRIMARY,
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
                        button,
                        1,
                        false,
                        false,
                        false,
                        false,
                        button == MouseButton.PRIMARY,
                        false,
                        button == MouseButton.SECONDARY,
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
