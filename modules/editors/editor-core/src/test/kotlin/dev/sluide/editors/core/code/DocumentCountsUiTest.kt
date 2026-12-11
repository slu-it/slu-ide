package dev.sluide.editors.core.code

import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.PythonSampleViewer
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.WordCountResult
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.PickResult
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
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
import java.time.Duration
import java.util.concurrent.Callable
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The words and size items of a real [CodeView]'s status line: the connections from the text, the selection, the saved
 * format and the word counter to the counting and the items, and their end with the view. Needs a display: the items
 * follow the area's text and selection, which change only in a view, and the menus are popups. What the counts and
 * labels are, and how a stale count is dropped, is `DocumentCountsTest`'s, `LatestCountTest`'s and
 * `WordCountersTest`'s.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class DocumentCountsUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private val opened = mutableListOf<CodeView>()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 300.0)
        stage.show()
    }

    @AfterEach
    fun tearDown(robot: FxRobot) {
        robot.interact {
            Window.getWindows().filterIsInstance<ContextMenu>().forEach { it.hide() }
            opened.forEach { it.dispose() }
        }
    }

    private val host =
        object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}
        }

    /** A hosted view of a file [name] with the [bytes], highlighted by [highlighter] (plain text without one). */
    private fun open(
        robot: FxRobot,
        bytes: ByteArray,
        highlighter: SyntaxHighlighter? = null,
        name: String = "file${opened.size}.txt",
    ): CodeView {
        val file = dir.resolve(name).apply { writeBytes(bytes) }
        val view =
            WaitForAsyncUtils.asyncFx<CodeView> { CodeView(file, highlighter, countPause = Duration.ofMillis(1)) }.get()
        opened += view
        robot.interact {
            container.children.setAll(view.node)
            view.host = host
        }
        return view
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    private fun item(
        view: CodeView,
        styleClass: String,
    ): Label? = fx { view.node.lookup(".$styleClass") as Label? }

    /** The text of the item, `null` while it is not in the line. */
    private fun text(
        view: CodeView,
        styleClass: String,
    ): String? = fx { item(view, styleClass)?.text }

    /** Waits until the item shows [expected] (a poll with a deadline: the count is on another thread), then asserts it. */
    private fun awaitText(
        view: CodeView,
        styleClass: String,
        expected: String?,
    ) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (text(view, styleClass) != expected && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(expected, text(view, styleClass))
    }

    /** Clicks [node] with the primary button and fires the one item of the menu that opens, as the user would. */
    private fun fireMenuOf(
        robot: FxRobot,
        node: Node,
    ) {
        robot.interact {
            val centre = node.localToScene(node.layoutBounds.centerX, node.layoutBounds.centerY)
            val screen = node.localToScreen(node.layoutBounds.centerX, node.layoutBounds.centerY)
            Event.fireEvent(
                node,
                MouseEvent(
                    MouseEvent.MOUSE_CLICKED,
                    centre.x,
                    centre.y,
                    screen.x,
                    screen.y,
                    MouseButton.PRIMARY,
                    1,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    true,
                    false,
                    true,
                    PickResult(node, centre.x, centre.y),
                ),
            )
        }
        robot.interact {
            val menu = Window.getWindows().filterIsInstance<ContextMenu>().single { it.isShowing }
            menu.items.single().fire()
            menu.hide()
        }
    }

    /** The style classes of the line's shown metrics, left to right. */
    private fun metricsInOrder(view: CodeView): List<String> =
        fx {
            view.node
                .lookupAll(".status-metric")
                .filter { it.isVisible }
                .sortedBy { it.localToScene(0.0, 0.0).x }
                .map { node -> node.styleClass.single { it.startsWith("status-") && it != "status-metric" } }
        }

    @Test
    fun `a plain-text file shows its words and size, following edits, the selection and a reload`(robot: FxRobot) {
        val view = open(robot, "one two three\n".toByteArray())

        awaitText(view, "status-size", "14 B")
        assertEquals("3 words", text(view, "status-words"))
        assertEquals("14 bytes", fx { item(view, "status-size")?.tooltip?.text })
        assertEquals(
            listOf(
                "status-caret",
                "status-words",
                "status-characters",
                "status-lines",
                "status-size",
                "status-encoding",
                "status-line-endings",
            ),
            metricsInOrder(view),
        )

        robot.interact { view.area.appendText("four ") }
        awaitText(view, "status-words", "4 words")
        assertEquals("19 B", text(view, "status-size"))

        robot.interact { view.area.selectRange(0, 7) }
        awaitText(view, "status-words", "2 of 4 words")
        assertEquals("19 B", text(view, "status-size"), "a selection keeps the size")

        // Saved first: a view with unsaved changes would keep its text over the file's.
        robot.interact { view.save() }
        dir.resolve("file0.txt").writeBytes("a b\n".toByteArray())
        robot.interact { view.reload() }
        awaitText(view, "status-words", "2 words")
        assertEquals("4 B", text(view, "status-size"))
    }

    @Test
    fun `converting line endings and encoding recounts the size, and an invalid file is counted as UTF-8`(
        robot: FxRobot,
    ) {
        val view = open(robot, "Grüße\r\nb\r\n".toByteArray(Charsets.ISO_8859_1))
        awaitText(view, "status-size", "10 B")

        fireMenuOf(robot, assertNotNull(item(view, "status-line-endings")))
        awaitText(view, "status-size", "8 B")

        robot.interact {
            view.node
                .lookupAll(".encoding-banner .button")
                .filterIsInstance<Button>()
                .single()
                .fire()
        }
        awaitText(view, "status-size", "10 B")
        assertEquals("10 bytes", fx { item(view, "status-size")?.tooltip?.text })

        val invalid = open(robot, "a".toByteArray() + 0x81.toByte())
        awaitText(invalid, "status-size", "4 B")
        assertEquals(
            "4 bytes as UTF-8 (the file is neither valid UTF-8 nor Windows-1252)",
            fx { item(invalid, "status-size")?.tooltip?.text },
        )
    }

    @Test
    fun `a code file shows its size and no words until a counter is set, and closing it takes the words away`(
        robot: FxRobot,
    ) {
        val view = open(robot, "x = 1\n".toByteArray(), PythonSampleViewer().sourceHighlighter, "main.py")
        awaitText(view, "status-size", "6 B")
        assertNull(item(view, "status-words"), "counted together with the size: no words in code")

        val handle = fx { view.extensible.setWordCounter { text, _ -> WordCountResult(text.length, null) } }
        awaitText(view, "status-words", "6 words")

        robot.interact { handle.close() }
        awaitText(view, "status-words", null)
        assertEquals("6 B", text(view, "status-size"))
    }

    @Test
    fun `a closed view's items leave the line`(robot: FxRobot) {
        val view = open(robot, "one two\n".toByteArray())
        awaitText(view, "status-words", "2 words")
        val words = assertNotNull(item(view, "status-words"))
        val size = assertNotNull(item(view, "status-size"))

        robot.interact {
            view.dispose()
            opened -= view
        }

        assertTrue(fx { words.parent == null && size.parent == null })
    }

    @Test
    fun `a count under way when the items are closed is not shown`(robot: FxRobot) {
        // A held executor: the shared counting thread would race the closing.
        val held = ArrayDeque<Runnable>()
        val line = fx { StatusLine() }
        val items =
            fx {
                DocumentCountItems(
                    CodeArea("one two"),
                    SavedFormat(),
                    WordCounters(PLAIN_WORDS),
                    executor = held::addLast,
                )
            }
        val attached = fx { items.attach(line) { AutoCloseable {} } }
        assertEquals(1, held.size, "counted at once")

        robot.interact { attached.unsubscribe() }
        held.removeFirst().run()
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(emptyList(), fx { line.childrenUnmodifiable.filterIsInstance<Label>() })
    }

    /**
     * Attaches items over "one two" to a line, counting on a held executor (the shared thread would race the
     * changes), with [before] done to the area first and [after] once attached, then runs the count taken at the attach
     * and returns the size the line shows, `null` if none: that count was dropped as stale.
     */
    private fun sizeAfterFirstCount(
        robot: FxRobot,
        before: (CodeArea) -> Unit = {},
        after: (CodeArea) -> Unit = {},
    ): String? {
        val held = ArrayDeque<Runnable>()
        val area = fx { CodeArea("one two").also(before) }
        val line = fx { StatusLine() }
        val items =
            fx { DocumentCountItems(area, SavedFormat(), WordCounters(PLAIN_WORDS), executor = held::addLast) }
        var following = false
        val textChanged = { action: () -> Unit ->
            val changes = area.plainTextChanges().subscribe { action() }
            following = true
            AutoCloseable {
                changes.unsubscribe()
                following = false
            }
        }
        val attached = fx { items.attach(line, textChanged) }
        assertEquals(emptyList(), fx { line.childrenUnmodifiable.filterIsInstance<Label>() }, "no room before a count")
        robot.interact { after(area) }
        assertEquals(1, held.size, "counted at once, and not again within the pause")

        held.removeFirst().run()
        WaitForAsyncUtils.waitForFxEvents()
        val shown =
            fx {
                line.childrenUnmodifiable.filterIsInstance<Label>().singleOrNull {
                    "status-size" in
                        it.styleClass
                }
            }
        robot.interact { attached.unsubscribe() }
        assertFalse(following, "closing stops following the text")
        return shown?.text
    }

    @Test
    fun `the items take their room with the first count, which a caret move leaves current`(robot: FxRobot) {
        assertEquals("7 B", sizeAfterFirstCount(robot))
        assertEquals("7 B", sizeAfterFirstCount(robot) { it.moveTo(3) }, "a caret move counts nothing again")
    }

    @Test
    fun `a selection, its end and an edit make the count before them stale`(robot: FxRobot) {
        assertNull(sizeAfterFirstCount(robot) { it.selectRange(0, 3) })
        assertNull(sizeAfterFirstCount(robot, { it.selectRange(0, 3) }) { it.deselect() })
        assertNull(sizeAfterFirstCount(robot) { it.appendText("x") })
    }
}
