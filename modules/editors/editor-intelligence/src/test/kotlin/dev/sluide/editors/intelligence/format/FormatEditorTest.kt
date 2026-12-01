package dev.sluide.editors.intelligence.format

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.intelligence.REFORMAT_KEYS
import dev.sluide.testsupport.LogCapture
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * One editor's format actions over a fake source: the snapshot it gets, a result applied as one small edit with the
 * caret, the notes, the menu items. The source's thread and the way back are queues run by hand.
 */
class FormatEditorTest {
    private val file = Path.of("/p/a.json")
    private val editor = FakeCodeEditor(file, "{\"a\":1}\n")
    private val tasks = ArrayDeque<Runnable>()
    private val dispatched = ArrayDeque<Runnable>()
    private val notes = mutableListOf<Pair<Int, String>>()

    /** What the source was asked: file, action and request. */
    private val asked = mutableListOf<Triple<Path, FormatAction, FormatRequest>>()

    /** Whether the source's last run was cancelled when it answered. */
    private var cancelledWhenAnswering: Boolean? = null

    /** What the source answers next, given the request. */
    private var answer: (FormatRequest) -> FormatResult? = { FormatResult.Unchanged }

    private val source =
        object : FormatSource {
            override val actions = listOf(FormatAction.SORT_KEYS, FormatAction.REFORMAT)

            override fun format(
                file: Path,
                action: FormatAction,
                request: FormatRequest,
                cancelled: () -> Boolean,
            ): FormatResult? {
                asked += Triple(file, action, request)
                cancelledWhenAnswering = cancelled()
                return answer(request)
            }
        }

    private val formats =
        FormatEditor(editor, source, tasks::addLast, dispatched::addLast) { at, text ->
            notes +=
                at to text
        }

    /** Runs the source's work and what it hands back until both queues are empty. */
    private fun settle() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.run()
            dispatched.removeFirstOrNull()?.run()
        }
    }

    @Test
    fun `a run asks the source on a snapshot of the editor and applies the part that differs, then moves the caret`() {
        editor.caret = 3
        editor.indentStyle = IndentStyle(useTabs = true, size = 2)
        answer = { FormatResult.Changed(0, it.text.length, "{\"a\": 1}\n", 4) }

        assertTrue(formats.run(FormatAction.REFORMAT))
        assertEquals(emptyList(), editor.appliedEdits, "not before the source answered")
        settle()

        val request = FormatRequest("{\"a\":1}\n", null, 3, IndentStyle(useTabs = true, size = 2))
        assertEquals(listOf(Triple(file, FormatAction.REFORMAT, request)), asked)
        assertEquals(listOf(listOf(OffsetEdit(5, 5, " "))), editor.appliedEdits, "one small edit, one undo step")
        assertEquals("{\"a\": 1}\n", editor.text)
        assertEquals(listOf(4), editor.caretMoves)
        assertEquals(emptyList(), notes)
        assertEquals(false, cancelledWhenAnswering, "a run nothing cancelled")
    }

    /** As [settle], but an exception that escapes the source's run goes nowhere, as on the source's thread. */
    private fun settleLosingEscapes() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.let { runCatching { it.run() } }
            dispatched.removeFirstOrNull()?.run()
        }
    }

    @Test
    fun `a selection reaches the source, an empty one as none`() {
        editor.selected = IndexRange(1, 4)
        editor.caret = 4
        formats.run(FormatAction.SORT_KEYS)
        editor.selected = IndexRange(2, 2)
        settle()
        formats.run(FormatAction.SORT_KEYS)
        settle()

        assertEquals(listOf(IndexRange(1, 4), null), asked.map { it.third.selection })
    }

    @Test
    fun `no change needed and a refusal are noted at the caret, a null answer notes nothing`() {
        editor.caret = 2
        answer = { null }
        formats.run(FormatAction.REFORMAT)
        settle()
        answer = { FormatResult.Unchanged }
        formats.run(FormatAction.SORT_KEYS)
        settle()
        answer = { FormatResult.Refused("Line 1 has a syntax error.") }
        formats.run(FormatAction.REFORMAT)
        settle()

        assertEquals(listOf(2 to "Keys already sorted", 2 to "Line 1 has a syntax error."), notes)
        assertEquals(emptyList(), editor.appliedEdits)
    }

    @Test
    fun `the menu has an item per action of the source in the menus' order, named for the selection`() {
        assertEquals(listOf(FormatAction.REFORMAT, FormatAction.SORT_KEYS), formats.actions)
        assertEquals(listOf("Reformat File", "Sort Keys"), formats.menuItems().map { it.text })
        assertEquals(REFORMAT_KEYS, formats.menuItems().first().accelerator, "shown only: the key binding takes it")
        assertNull(formats.menuItems().last().accelerator)

        editor.selected = IndexRange(1, 3)

        assertEquals(listOf("Reformat Selection", "Sort Keys in Selection"), formats.menuItems().map { it.text })
        assertTrue(formats.menuItems().none { it.isDisable })
    }

    @Test
    fun `an item runs its action`() {
        formats.menuItems().last().fire()
        settle()

        assertEquals(listOf(FormatAction.SORT_KEYS), asked.map { it.second })
    }

    @Test
    fun `in a read-only editor the items are disabled and say why`() {
        editor.editable = false

        val items = formats.menuItems()

        assertEquals(listOf("Reformat File (read-only)", "Sort Keys (read-only)"), items.map { it.text })
        assertTrue(items.all { it.isDisable })
        items.first().fire()
        settle()
        assertEquals(emptyList(), asked, "a disabled item runs nothing")
    }

    @Test
    fun `an action the source does not offer is not taken and runs nothing`() {
        assertFalse(formats.run(FormatAction.MINIFY))
        settle()

        assertEquals(emptyList(), asked)
    }

    @Test
    fun `a request while a run is out is taken but ignored, the next one after it runs`() {
        assertTrue(formats.run(FormatAction.REFORMAT))
        assertTrue(formats.run(FormatAction.SORT_KEYS), "taken, so the key does nothing else")
        settle()
        assertEquals(listOf(FormatAction.REFORMAT), asked.map { it.second })

        formats.run(FormatAction.SORT_KEYS)
        settle()

        assertEquals(listOf(FormatAction.REFORMAT, FormatAction.SORT_KEYS), asked.map { it.second })
    }

    @Test
    fun `a result for a text that changed meanwhile is dropped with a note`() {
        answer = { FormatResult.Changed(0, it.text.length, "{\"a\": 1}\n", 4) }
        formats.run(FormatAction.REFORMAT)
        tasks.removeFirst().run()
        editor.edit(8, 8, "x")
        editor.caret = 9

        settle()

        assertEquals(emptyList(), editor.appliedEdits)
        assertEquals("{\"a\":1}\nx", editor.text)
        assertEquals(listOf(9 to "The text changed. Try again."), notes)
    }

    @Test
    fun `a change that shrinks to nothing is noted as no change needed`() {
        editor.caret = 1
        answer = { FormatResult.Changed(1, 4, it.text.substring(1, 4), 2) }

        formats.run(FormatAction.REFORMAT)
        settle()

        assertEquals(emptyList(), editor.appliedEdits)
        assertEquals(emptyList(), editor.caretMoves)
        assertEquals(listOf(1 to "Already formatted"), notes)
    }

    @Test
    fun `an editor that turned read-only meanwhile keeps its text and says why`() {
        answer = { FormatResult.Changed(0, it.text.length, "{\"a\": 1}\n", 4) }
        formats.run(FormatAction.REFORMAT)
        editor.editable = false

        settle()

        assertEquals("{\"a\":1}\n", editor.text)
        assertEquals(emptyList(), editor.caretMoves)
        assertEquals(listOf(0 to "The file is read-only."), notes)
    }

    @Test
    fun `a source that throws is logged without the text and noted as failed`() {
        answer = { throw IllegalStateException("quoting ${it.text}") }
        formats.run(FormatAction.SORT_KEYS)

        val log =
            LogCapture(FormatEditor::class.java.name).use { capture ->
                settleLosingEscapes()
                capture.messages()
            }

        assertEquals(listOf(0 to "Sort Keys failed."), notes)
        assertTrue("IllegalStateException" in log.single() && "Sort Keys" in log.single(), log.single())
        assertFalse("quoting" in log.single(), "no text in the log")
        formats.run(FormatAction.REFORMAT)
        assertEquals(1, tasks.size, "the next run starts")
    }

    @Test
    fun `detaching cancels the run out and drops its result`() {
        answer = { FormatResult.Changed(0, it.text.length, "{\"a\": 1}\n", 4) }
        formats.run(FormatAction.REFORMAT)

        formats.close()
        settle()

        assertEquals(true, cancelledWhenAnswering)
        assertEquals(emptyList(), editor.appliedEdits)
        assertEquals(emptyList(), notes)
    }

    @Test
    fun `a change of the text cancels the run out`() {
        answer = { null }
        formats.run(FormatAction.REFORMAT)

        editor.edit(0, 0, " ")
        settle()

        assertEquals(true, cancelledWhenAnswering)
        assertEquals(listOf(0 to "The text changed. Try again."), notes)
    }

    @Test
    fun `a result made for the file's old name is dropped with a note`() {
        answer = { FormatResult.Changed(0, it.text.length, "{\"a\": 1}\n", 4) }
        formats.run(FormatAction.REFORMAT)

        formats.fileChanged()
        settle()

        assertEquals(true, cancelledWhenAnswering)
        assertEquals(emptyList(), editor.appliedEdits)
        assertEquals(listOf(0 to "The text changed. Try again."), notes)
    }

    @Test
    fun `a change outside the text it was made for is noted as failed and changes nothing`() {
        answer = { FormatResult.Changed(0, it.text.length + 1, "x", 0) }
        formats.run(FormatAction.REFORMAT)

        LogCapture(FormatEditor::class.java.name).use { settleLosingEscapes() }

        assertEquals(emptyList(), editor.appliedEdits)
        assertEquals("{\"a\":1}\n", editor.text)
        assertEquals(listOf(0 to "Reformat failed."), notes)
    }

    @Test
    fun `a read-only editor is told so at once, without asking the source`() {
        editor.editable = false
        editor.caret = 2

        assertTrue(formats.run(FormatAction.REFORMAT), "the key is taken")

        assertTrue(tasks.isEmpty(), "nothing runs")
        settle()
        assertEquals(emptyList(), asked)
        assertEquals(listOf(2 to "The file is read-only."), notes)
    }
}
