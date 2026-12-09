package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeView
import dev.sluide.editors.core.code.UNDO_HISTORY
import javafx.scene.Scene
import javafx.scene.control.IndexRange
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.reactfx.Subscription
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.lang.ref.WeakReference
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `ExtensibleCodeEditor.applyEdits` with a selection (ADR 0206): what it selects, and the selections undo and redo give
 * back (`UndoSelections`). Needs a display: undo, the selection and scrolling exist only in a real area.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class EditsWithSelectionUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 500.0, 300.0)
        stage.show()
    }

    /** A plain-text code view of [text], shown and extended through a host; the editor its extension got. */
    private fun plain(
        robot: FxRobot,
        text: String,
    ): Pair<CodeView, ExtensibleCodeEditor> {
        val file = dir.resolve("notes.txt").apply { writeText(text) }
        val view = WaitForAsyncUtils.asyncFx<CodeView> { DefaultTextFileViewer().open(file) as CodeView }.get()
        val editors = mutableListOf<ExtensibleCodeEditor>()
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editors += editor
                    null
                }
            }
        val host =
            object : FileViewHost {
                private val services =
                    WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

                override fun openFile(file: Path) = false

                override fun openWebPage(uri: URI) {}

                override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
            }
        robot.interact {
            container.children.setAll(view.node)
            view.host = host
        }
        return view to editors.single()
    }

    private val CodeView.anchorAndCaret: Pair<Int, Int>
        get() = WaitForAsyncUtils.asyncFx<Pair<Int, Int>> { area.anchor to area.caretPosition }.get()

    /** Wraps "two" of "one two three" in `**` and selects it, as one undo step. */
    private fun bold(
        robot: FxRobot,
        editor: ExtensibleCodeEditor,
    ) = robot.interact {
        assertTrue(editor.applyEdits(listOf(OffsetEdit(7, 7, "**"), OffsetEdit(4, 4, "**")), IndexRange(6, 9)))
    }

    @Test
    fun `edits with a selection select exactly it, and one undo restores the text and the selection before`(
        robot: FxRobot,
    ) {
        val (view, editor) = plain(robot, "one two three\n" + (1..200).joinToString("\n") { "line $it" })
        robot.interact { view.area.selectRange(4, 7) }

        bold(robot, editor)

        assertTrue(view.area.text.startsWith("one **two** three\n"))
        assertEquals(IndexRange(6, 9), view.area.selection)
        assertEquals(6 to 9, view.anchorAndCaret, "the anchor at the start, the caret at the end")
        robot.interact { view.area.undo() }
        assertTrue(view.area.text.startsWith("one two three\n"), "one undo step")
        assertEquals(4 to 7, view.anchorAndCaret, "the selection before")
        robot.interact { view.area.redo() }
        assertEquals(6 to 9, view.anchorAndCaret, "redone: the selection after")
        robot.interact { view.area.undo() }

        val end = WaitForAsyncUtils.asyncFx<Int> { view.area.length }.get()
        robot.interact {
            assertTrue(editor.applyEdits(listOf(OffsetEdit(end, end, "\r\n!")), IndexRange(end + 1, end + 2)))
        }
        assertEquals(end + 1 to end + 2, view.anchorAndCaret, "offsets in the text after the edits")
        assertTrue(view.area.text.endsWith("line 200\n!"))
        assertTrue(view.area.lastVisibleParToAllParIndex() >= 200, "the caret in view")

        robot.interact { view.area.showParagraphAtTop(0) }
        robot.interact { assertTrue(editor.applyEdits(emptyList(), IndexRange(end - 4, end - 2))) }
        assertEquals(end - 4 to end - 2, view.anchorAndCaret, "no edits: only selected")
        assertTrue(view.area.lastVisibleParToAllParIndex() >= 200, "and scrolled to")
        robot.interact { assertTrue(editor.applyEdits(emptyList(), IndexRange(0, 3))) }
        robot.interact {
            val outside =
                assertFailsWith<IllegalArgumentException> {
                    editor.applyEdits(listOf(OffsetEdit(0, 3, "")), IndexRange(0, end + 1))
                }
            val range = IndexRange(0, end + 1)
            assertEquals("The selection $range is outside the text after the edits (${end - 1})", outside.message)
            assertFailsWith<IllegalArgumentException> {
                editor.applyEdits(listOf(OffsetEdit(0, 3, "")), IndexRange(-1, 0))
            }
        }
        assertTrue(view.area.text.startsWith("one two"), "a selection outside the text after the edits changes nothing")

        val lock = WaitForAsyncUtils.asyncFx<AutoCloseable> { editor.lock() }.get()
        robot.interact { assertFalse(editor.applyEdits(listOf(OffsetEdit(0, 3, "")), IndexRange(1, 1))) }
        assertTrue(view.area.text.startsWith("one two"), "refused while locked")
        assertEquals(0 to 3, view.anchorAndCaret, "nor selected")
        robot.interact { lock.close() }
    }

    @Test
    fun `undoing a later step leaves the caret where the undo puts it, not at the selection of the step before`(
        robot: FxRobot,
    ) {
        val (view, editor) = plain(robot, "one two three\n" + (1..200).joinToString("\n") { "line $it" })
        robot.interact { view.area.selectRange(4, 7) }
        bold(robot, editor)
        val far = WaitForAsyncUtils.asyncFx<Int> { view.area.length - 3 }.get()
        robot.interact { view.area.insertText(far, "x") }

        robot.interact { view.area.undo() }

        assertTrue(view.area.text.startsWith("one **two** three\n"), "only the later step undone")
        assertEquals(far to far, view.anchorAndCaret, "at the undone change")
        robot.interact { view.area.redo() }
        assertEquals(far + 1 to far + 1, view.anchorAndCaret, "redone: after the change")

        robot.interact {
            view.area.undo()
            view.area.undo()
        }
        assertTrue(view.area.text.startsWith("one two three\n"), "the bold step undone after it")
        assertEquals(4 to 7, view.anchorAndCaret, "its selection before")
    }

    @Test
    fun `of two steps, undo and redo give back the selections of the step undone or redone, scrolled into view`(
        robot: FxRobot,
    ) {
        val (view, editor) = plain(robot, "one two three\n" + (1..200).joinToString("\n") { "line $it" })
        robot.interact { view.area.selectRange(4, 7) }
        bold(robot, editor)
        val end = WaitForAsyncUtils.asyncFx<Int> { view.area.length }.get()
        robot.interact { assertTrue(editor.applyEdits(listOf(OffsetEdit(end, end, "!")), IndexRange(end, end + 1))) }

        robot.interact { view.area.undo() }
        assertEquals(6 to 9, view.anchorAndCaret, "the second undone: the selection before it")
        assertEquals(0, view.area.firstVisibleParToAllParIndex(), "scrolled to it, away from the undone change")
        robot.interact { view.area.redo() }
        assertEquals(end to end + 1, view.anchorAndCaret, "the second redone, not the first undone")
    }

    @Test
    fun `undoing a step before one with a selection keeps the caret where the undo puts it`(robot: FxRobot) {
        val (view, editor) = plain(robot, "one two three\n" + (1..200).joinToString("\n") { "line $it" })
        val far = WaitForAsyncUtils.asyncFx<Int> { view.area.length - 3 }.get()
        robot.interact { view.area.insertText(far, "x") }
        robot.interact { view.area.selectRange(4, 7) }
        bold(robot, editor)
        robot.interact { view.area.undo() }
        assertEquals(4 to 7, view.anchorAndCaret)

        robot.interact { view.area.undo() }

        assertEquals(far to far, view.anchorAndCaret, "at the undone change, not the bold step's selection")
    }

    @Test
    fun `the last 100 steps give their selections back, older ones are forgotten with the undo history`(
        robot: FxRobot,
    ) {
        val (view, editor) = plain(robot, "abcdef\n")
        robot.interact {
            view.area.selectRange(2, 4)
            repeat(101) { assertTrue(editor.applyEdits(listOf(OffsetEdit(0, 0, "x")), IndexRange(0, 1))) }
            repeat(100) { view.area.undo() }
        }

        assertEquals(0 to 1, view.anchorAndCaret, "the second step undone: the selection the first one set")
        assertEquals("xabcdef\n", view.area.text)
        assertFalse(view.area.isUndoAvailable, "the first step is forgotten")
    }

    @Test
    fun `a step the undo history forgot is let go of, and redoing a later step selects nothing of it`(robot: FxRobot) {
        val (view, editor) = plain(robot, "one two three\n")
        robot.interact { view.area.selectRange(4, 7) }
        bold(robot, editor)
        val step = WeakReference(WaitForAsyncUtils.asyncFx<Any> { view.area.undoManager.nextUndo }.get())
        robot.interact {
            repeat(UNDO_HISTORY) {
                view.area.undoManager.preventMerge()
                view.area.insertText(0, "x")
            }
        }

        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (step.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(step.get())

        robot.interact {
            view.area.undo()
            view.area.redo()
        }
        assertEquals(1 to 1, view.anchorAndCaret, "where RichTextFX puts it, not the selection before the bold step")
    }

    @Test
    fun `edits that change nothing leave the selection that undo gives back to the step before`(robot: FxRobot) {
        val (view, editor) = plain(robot, "one two three\n")
        robot.interact { view.area.selectRange(4, 7) }
        bold(robot, editor)
        robot.interact { assertTrue(editor.applyEdits(listOf(OffsetEdit(0, 3, "one")), IndexRange(0, 3))) }
        assertEquals(0 to 3, view.anchorAndCaret, "selected all the same")

        robot.interact { view.area.undo() }

        assertEquals("one two three\n", view.area.text)
        assertEquals(4 to 7, view.anchorAndCaret, "the selection before the bold step")
    }

    @Test
    fun `wiping the view lets go of the remembered undo steps and of the wiped text`(robot: FxRobot) {
        val (view, editor) = plain(robot, "one two three\n")
        bold(robot, editor)
        val step = WeakReference(WaitForAsyncUtils.asyncFx<Any> { view.area.undoManager.nextUndo }.get())
        // The undo step that clears the text holds all of it, until the undo history is forgotten.
        var wiping = WeakReference<Any>(null)
        val changes =
            WaitForAsyncUtils
                .asyncFx<Subscription> {
                    // Subscribed after the undo manager, which has taken the change.
                    view.area.multiPlainChanges().subscribe { wiping = WeakReference(view.area.undoManager.nextUndo) }
                }.get()

        robot.interact { view.wipe() }
        robot.interact {
            changes.unsubscribe()
            // Asking also drops what the undo manager cached as its next undo: UndoFX keeps it until asked again.
            assertNull(view.area.undoManager.nextUndo, "the history is forgotten")
        }

        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while ((step.get() != null || wiping.get() != null) && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(step.get(), "the step")
        assertNull(wiping.get(), "the undo step that wiped the text")
    }
}
