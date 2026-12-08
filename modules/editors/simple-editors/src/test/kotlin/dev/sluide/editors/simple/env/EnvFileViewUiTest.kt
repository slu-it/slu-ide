package dev.sluide.editors.simple.env

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.TextChange
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.code.CodeViewDriver
import dev.sluide.editors.core.code.codeView
import dev.sluide.editors.core.code.openCodeView
import dev.sluide.editors.core.press
import dev.sluide.textediting.CommentSyntax
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ToggleButton
import javafx.scene.input.Clipboard
import javafx.scene.input.KeyCode
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.Subscription
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A `.env` file in a real code view of [EnvFileViewer], with its values masked ([EnvValueMasks]). Needs a display
 * (`uiTest`): styles, focus and the toolbar exist only in a shown view.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class EnvFileViewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = VBox()

    /** Something else in the window to give the focus to. */
    private lateinit var elsewhere: Button

    @Start
    fun start(stage: Stage) {
        // Controls need the toolkit, which is started for this method.
        elsewhere = Button("elsewhere")
        stage.scene = Scene(container, 600.0, 300.0)
        stage.show()
    }

    private val text = "FIRST=one\n# Database\nDB_PASSWORD=\"s3cret\" # rotated\nexport TOKEN=abc\n"

    private fun open(
        robot: FxRobot,
        name: String = ".env",
        dispatch: ((Runnable) -> Unit)? = null,
    ): CodeViewDriver {
        val file = dir.resolve(name).apply { writeText(text) }
        val viewer = EnvFileViewer()
        val view =
            WaitForAsyncUtils
                .asyncFx<CodeViewDriver> {
                    if (dispatch == null) {
                        viewer.open(file).codeView()
                    } else {
                        // As the viewer opens it, with the highlighting handed to [dispatch].
                        openCodeView(file, viewer, dispatch) { EnvValueMasks(it) }
                    }
                }.get()
        robot.interact {
            container.children.setAll(view.node, elsewhere)
            view.focusText()
        }
        return view
    }

    /** The nearest [WrappingToolbar] holding [node], also inside a toolbar group. */
    private fun toolbarOf(node: Node): WrappingToolbar =
        checkNotNull(generateSequence(node.parent) { it.parent }.filterIsInstance<WrappingToolbar>().firstOrNull()) {
            "$node is in no toolbar"
        }

    private fun CodeViewDriver.isMasked(snippet: String): Boolean {
        val start = area.text.indexOf(snippet)
        return (start until start + snippet.length).all { "masked" in area.getStyleOfChar(it) }
    }

    private fun CodeViewDriver.isShown(snippet: String): Boolean {
        val start = area.text.indexOf(snippet)
        return (start until start + snippet.length).none { "masked" in area.getStyleOfChar(it) }
    }

    /** Turns Show values on or off, as clicking it does. */
    private fun showValues(
        robot: FxRobot,
        shown: Boolean,
    ) = robot.interact { robot.lookup(".env-show-values").queryAs(ToggleButton::class.java).isSelected = shown }

    @Test
    fun `values are masked when the file opens, also on the caret's first line`(robot: FxRobot) {
        val view = open(robot)

        assertTrue(view.isMasked("one"))
        assertTrue(view.isMasked("\"s3cret\""))
        assertTrue(view.isMasked("abc"))
        assertTrue(view.isShown("FIRST=") && view.isShown("# Database") && view.isShown(" # rotated"))
        assertTrue(view.isShown("export TOKEN="))
        val toggle = robot.lookup(".env-show-values").queryAs(ToggleButton::class.java)
        assertEquals("Show values", toggle.text)
        assertFalse(toggle.isSelected)
        assertEquals("Show the values of all lines, not only the one with the caret", toggle.tooltip?.text)
        val wrap = view.softWrapButton
        val toolbar = toolbarOf(toggle)
        assertSame(toolbar, toolbarOf(wrap), "in the same toolbar")
        val wrapBounds = toolbar.sceneToLocal(wrap.localToScene(wrap.boundsInLocal))
        assertEquals(0.0, wrapBounds.minX, 10.0, "Soft Wrap on the far left")
        assertTrue(wrapBounds.maxX < toggle.boundsInParent.minX)
    }

    @Test
    fun `the line with the caret is revealed while the text has the focus`(robot: FxRobot) {
        val view = open(robot)

        robot.interact { view.area.moveTo(2, 3) }
        assertTrue(view.isShown("\"s3cret\""))
        assertTrue(view.isMasked("one") && view.isMasked("abc"))

        robot.interact { view.area.moveTo(0, 0) }
        assertTrue(view.isShown("one"))
        assertTrue(view.isMasked("\"s3cret\""))

        robot.interact { elsewhere.requestFocus() }
        assertTrue(view.isMasked("one"))

        robot.interact { view.focusText() }
        assertTrue(view.isShown("one"))
    }

    @Test
    fun `lines typed or pasted are masked once the caret leaves them`(robot: FxRobot) {
        val view = open(robot)
        val area = view.area

        robot.interact {
            area.moveTo(area.length)
            area.insertText(area.caretPosition, "NEW=pasted\nMORE=lines")
        }
        assertTrue(view.isShown("lines"))
        assertTrue(view.isMasked("pasted"), "masked right away, before highlighting")

        robot.interact { area.moveTo(0) }
        assertTrue(view.isMasked("lines"))
    }

    @Test
    fun `replacing all and undoing it masks the values right away`(robot: FxRobot) {
        // The highlighting pass never runs: only the synchronous masking can hide the values.
        val view = open(robot, dispatch = {})
        val bar = view.findBar

        robot.interact {
            bar.open(replacing = true)
            bar.regex.isSelected = true
            bar.query.text = "=(.*)"
            bar.replacement.text = "=$1"
            bar.replaceAll()
        }
        assertEquals(text, view.area.text)
        assertTrue(view.isMasked("one") && view.isMasked("\"s3cret\"") && view.isMasked("abc"))

        robot.interact {
            bar.regex.isSelected = false
            bar.query.text = "one"
            bar.replacement.text = "two"
            bar.replaceAll()
            view.area.undo()
        }
        assertEquals(text, view.area.text)
        assertTrue(view.isMasked("one"), "the undone value")
    }

    @Test
    fun `replacing all of many matches masks the text once`(robot: FxRobot) {
        val file = dir.resolve(".env").apply { writeText((1..50).joinToString("") { "KEY$it=value$it\n" }) }
        var told = 0
        // The env viewer, with the masks told of the text through a counting wrapper of the editor.
        val viewer =
            object : CodeFileViewer(setOf("env"), CoreHighlighters.env, CommentSyntax.HASH) {
                override fun extend(editor: ExtensibleCodeEditor): AutoCloseable {
                    // Counts how often the masks are told of a change of the text.
                    val counting =
                        object : ExtensibleCodeEditor by editor {
                            override fun onTextChanged(action: () -> Unit): Subscription =
                                editor.onTextChanged {
                                    told++
                                    action()
                                }

                            override fun onTextChange(listener: (TextChange) -> Unit): AutoCloseable =
                                editor.onTextChange {
                                    told++
                                    listener(it)
                                }
                        }
                    return EnvValueMasks(counting)
                }
            }
        val view = WaitForAsyncUtils.asyncFx<CodeViewDriver> { viewer.open(file).codeView() }.get()
        robot.interact { container.children.setAll(view.node, elsewhere) }

        robot.interact {
            view.findBar.open(replacing = true)
            view.findBar.query.text = "value"
            view.findBar.replacement.text = "secret"
            view.findBar.replaceAll()
        }

        assertEquals(1, told)
        assertTrue(view.isMasked("secret1") && view.isMasked("secret50"))
    }

    @Test
    fun `pasted lines are masked right away, though the caret stays on its line`(robot: FxRobot) {
        val view = open(robot, dispatch = {})
        val area = view.area

        robot.interact {
            // Two lines replace two selected lines: the caret stays on line 3, at the end of the paste.
            area.selectRange(area.text.indexOf("# Database"), area.text.indexOf("export"))
            area.replaceSelection("NEW=pasted\nMORE=lines\n")
        }
        assertEquals(3, area.currentParagraph)
        assertTrue(view.isMasked("pasted") && view.isMasked("lines"))
        assertTrue(view.isShown("abc"), "the caret's line")
    }

    @Test
    fun `the caret's line is revealed after deleting or moving lines`(robot: FxRobot) {
        val view = open(robot, dispatch = {})
        val area = view.area

        robot.interact { area.moveTo(0, 2) }
        assertTrue(view.isShown("one"))
        // Shortcut+Y: the caret stays on line 0, which now holds the comment, then the password.
        robot.press(area, KeyCode.Y, shortcut = true)
        robot.press(area, KeyCode.Y, shortcut = true)
        assertEquals(0, area.currentParagraph)
        assertTrue(view.isShown("\"s3cret\""))
        assertTrue(view.isMasked("abc"))

        // Alt+Shift+Down: the password's line moves below the token's, with the caret.
        robot.press(area, KeyCode.DOWN, shift = true, alt = true)
        assertEquals(1, area.currentParagraph)
        assertTrue(view.isShown("\"s3cret\""))
        assertTrue(view.isMasked("abc"))
    }

    @Test
    fun `show values reveals all of them, until toggled off`(robot: FxRobot) {
        val view = open(robot)

        showValues(robot, true)
        assertTrue(view.isShown(text.trimEnd()))

        showValues(robot, false)
        assertTrue(view.isMasked("one") && view.isMasked("abc"))
    }

    @Test
    fun `copying, saving and the text keep the real values`(robot: FxRobot) {
        val view = open(robot)
        val file = dir.resolve(".env")

        robot.interact {
            view.area.selectAll()
            view.area.copy()
        }
        assertEquals(text, WaitForAsyncUtils.asyncFx<String> { Clipboard.getSystemClipboard().string }.get())

        robot.interact {
            view.area.insertText(0, "# top\n")
            view.save()
        }
        assertEquals("# top\n$text", file.readText())
        assertFalse(view.dirty.get())
    }

    @Test
    fun `a find match reveals its line, other matches stay masked`(robot: FxRobot) {
        val view = open(robot)
        val bar = view.findBar

        robot.interact {
            bar.open()
            bar.query.text = "c"
        }
        // The first match after the caret is in "s3cret", the focus is in the query.
        assertEquals(text.indexOf("cret"), view.area.selection.start)
        assertTrue(view.isShown("\"s3cret\""))
        assertTrue(view.isMasked("abc"))
        val other = text.indexOf("abc") + 2
        assertTrue("search-match" in view.area.getStyleOfChar(other), "marked, but masked over it")

        robot.interact { bar.next() }
        assertTrue(view.isShown("abc"))
        assertTrue(view.isMasked("\"s3cret\""))

        // A match at the end of its line reveals that line only.
        robot.interact { bar.query.text = "rotated" }
        assertTrue(view.isShown("\"s3cret\""))
        assertTrue(view.isMasked("abc"), "not the line after it")
    }

    @Test
    fun `a find match selected without moving the caret reveals its line`(robot: FxRobot) {
        val view = open(robot)
        val area = view.area
        val end = text.indexOf("abc") + 3
        robot.interact {
            view.findBar.open(fromSelection = false)
            view.findBar.query.text = "abc"
        }
        robot.interact { area.moveTo(end) }
        assertTrue(view.isMasked("abc"), "the focus is in the query, nothing is selected")

        robot.interact { area.selectRange(end - 3, end) }

        assertEquals(end, area.caretPosition)
        assertTrue(view.isShown("abc"))
    }

    @Test
    fun `a disposed view reveals no more and drops Show values`(robot: FxRobot) {
        val view = open(robot)
        robot.interact { view.dispose() }

        robot.interact { view.area.moveTo(text.indexOf("abc")) }

        assertTrue(view.isMasked("abc"))
        assertTrue(view.toolbarItems.isEmpty())
    }

    @Test
    fun `placeholder files show their values and a toolbar with Soft Wrap, without Show values`(robot: FxRobot) {
        val view = open(robot, ".env.example")

        assertTrue(view.isShown(text.trimEnd()))
        val wrap = view.softWrapButton
        assertTrue(wrap.isVisible && wrap.scene != null, "the toolbar shows")
        assertFalse(showValuesShown(robot))
        assertFalse(robot.lookup(".env-show-values").queryAs(ToggleButton::class.java).isManaged, "takes no space")
    }

    @Test
    fun `renamed to a placeholder file the values show, renamed back they are masked again`(robot: FxRobot) {
        val view = open(robot)

        robot.interact { view.moved(dir.resolve(".env.sample")) }

        assertTrue(view.isShown(text.trimEnd()))
        assertFalse(showValuesShown(robot))

        robot.interact { view.moved(dir.resolve(".env")) }

        assertTrue(view.isMasked("abc"))
        assertTrue(view.isMasked("\"s3cret\""))
        assertTrue(showValuesShown(robot))
    }

    /** Whether Show values is in the toolbar and takes space in it. */
    private fun showValuesShown(robot: FxRobot): Boolean {
        val toggle = robot.lookup(".env-show-values").queryAs(ToggleButton::class.java)
        return toggle.isVisible && toggle.isManaged
    }
}
