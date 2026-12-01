package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.editors.intelligence.navigation.FakeTargetView
import dev.sluide.editors.intelligence.navigation.LineReader
import dev.sluide.editors.intelligence.navigation.NavigationTarget
import dev.sluide.editors.intelligence.navigation.TargetChooser
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Go to definition and find usages over a fake symbol source: the jump and its record, the usages on the definition
 * itself, the list, the notes, and an answer dropped for a changed text or a newer question. The source's thread and
 * the way back are queues run by hand.
 */
class SourceNavigationTest {
    private val file = Path.of("/p/a.yml")
    private val editor = FakeCodeEditor(file, "a: &x 1\nb: *x\nc: *x\n")
    private val tasks = ArrayDeque<Runnable>()
    private val dispatched = ArrayDeque<Runnable>()
    private val source = FakeSymbolSource()
    private val records = mutableListOf<Pair<SourcePosition, SourcePosition>>()
    private val symbols =
        SymbolEditor(editor, source, tasks::addLast, dispatched::addLast) { from, to ->
            records +=
                from to to
        }
    private val view = FakeTargetView()

    // The places are in the editor's file, whose lines the editor has: nothing is read from disk.
    private val chooser =
        TargetChooser(editor, { file }, symbols::jump, view, LineReader { _, _ -> error("read from disk") })
    private val navigation = SourceNavigation(editor, symbols, chooser)

    /** The anchor at 4 with the aliases at 12 and 18, the second listed first. */
    private val anchor = SourceSymbol("x", SourceRange(4, 5), SourceRange(4, 5), listOf(range(18), range(12)), true)
    private val alias = anchor.copy(nameRange = range(12))

    private fun range(start: Int) = SourceRange(start, start + 1)

    /** Runs the source's work and what it hands back until both queues are empty. */
    private fun settle() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.run()
            dispatched.removeFirstOrNull()?.run()
        }
    }

    private fun answering(vararg symbols: Pair<Int, SourceSymbol?>) {
        val byOffset = symbols.toMap()
        source.answer = { byOffset[it] }
    }

    private fun place(
        line: Int,
        column: Int,
    ) = SourcePosition(file, line, column)

    @Test
    fun `Go to Definition on an alias jumps to the definition, recorded in the history`() {
        answering(12 to alias)
        editor.caret = 12
        navigation.goToDefinition(12)
        assertEquals(emptyList(), editor.caretMoves, "not before the source answered")
        settle()

        assertEquals(listOf(4), editor.caretMoves)
        assertEquals(listOf(place(1, 4) to place(0, 4)), records)
        assertFalse(view.isShowing)
        assertEquals(listOf(FakeSymbolSource.Asked(file, editor.text, 12)), source.asked)
    }

    @Test
    fun `Go to Definition on the definition itself lists its usages in the text's order, and taking one jumps`() {
        answering(4 to anchor)
        editor.caret = 4
        navigation.goToDefinition(4)
        settle()

        assertEquals(4 until 5, view.range)
        assertEquals(listOf(place(1, 4), place(2, 4)), view.items.map { it.position })
        assertEquals(listOf("b: *x", "c: *x"), view.items.map { it.lineText }, "the lines from the editor")
        assertFalse(view.note)
        assertEquals(emptyList(), editor.caretMoves)

        view.choose(1)
        assertEquals(listOf(18), editor.caretMoves)
        assertEquals(listOf(place(0, 4) to place(2, 4)), records)
    }

    @Test
    fun `Go to Definition on a definition with one usage jumps to it as Find Usages does`() {
        answering(4 to anchor.copy(usages = listOf(range(12))))
        navigation.goToDefinition(4)
        settle()

        assertEquals(listOf(12), editor.caretMoves)
        assertFalse(view.isShowing)
    }

    @Test
    fun `Go to Definition notes No declaration found at the name without a definition, at the word without a symbol`() {
        // A name with its sigil, wider than the word at the offset.
        answering(12 to alias.copy(nameRange = SourceRange(11, 13), definition = null))
        navigation.goToDefinition(12)
        settle()
        assertEquals(Triple(11 until 13, "No declaration found", true), Triple(view.range, view.placeholder, view.note))

        answering()
        navigation.goToDefinition(9)
        settle()
        assertEquals(Triple(8 until 9, "No declaration found", true), Triple(view.range, view.placeholder, view.note))

        navigation.goToDefinition(10)
        settle()
        assertEquals(10 until 10, view.range, "no word at a space: the offset")
        assertEquals(emptyList(), editor.caretMoves)
    }

    @Test
    fun `Find Usages lists two usages, jumps to a single one, and notes No usages found without any`() {
        answering(12 to alias)
        editor.caret = 12
        navigation.findUsages(12)
        settle()
        assertEquals(12 until 13, view.range)
        assertEquals(listOf(place(1, 4), place(2, 4)), view.items.map(NavigationTarget::position))

        answering(12 to alias.copy(usages = listOf(range(18))))
        navigation.findUsages(12)
        settle()
        assertEquals(listOf(18), editor.caretMoves)
        assertEquals(place(1, 4) to place(2, 4), records.single())
        assertFalse(view.isShowing, "the list hid for the jump")

        answering(12 to alias.copy(nameRange = SourceRange(11, 13), usages = emptyList()))
        navigation.findUsages(12)
        settle()
        assertEquals(Triple(11 until 13, "No usages found", true), Triple(view.range, view.placeholder, view.note))

        answering()
        navigation.findUsages(9)
        settle()
        assertEquals(Triple(8 until 9, "No usages found", true), Triple(view.range, view.placeholder, view.note))
    }

    @Test
    fun `an answer for a text that changed meanwhile neither jumps nor shows`() {
        answering(12 to alias)
        navigation.goToDefinition(12)
        editor.edit(0, 0, "")
        settle()
        navigation.findUsages(12)
        editor.edit(0, 0, "")
        settle()

        assertEquals(emptyList(), editor.caretMoves)
        assertFalse(view.isShowing)
    }

    @Test
    fun `a new question drops the answer of the one on its way, and hides the list shown`() {
        answering(12 to alias, 4 to anchor)
        navigation.findUsages(12)
        settle()
        assertTrue(view.isShowing)

        navigation.findUsages(4)
        assertFalse(view.isShowing, "hidden at once")
        navigation.goToDefinition(12)
        settle()

        assertEquals(listOf(4), editor.caretMoves, "only the newer question acted")
        assertFalse(view.isShowing)
        assertEquals(listOf(true), source.cancelledWhenAnswering.drop(1).take(1), "the older was cancelled")
    }

    @Test
    fun `closing hides the list shown`() {
        answering(4 to anchor)
        navigation.findUsages(4)
        settle()
        navigation.close()

        assertFalse(view.isShowing)
    }

    @Test
    fun `closing drops the answer on its way`() {
        answering(12 to alias)
        navigation.goToDefinition(12)
        navigation.close()
        settle()

        assertEquals(emptyList(), editor.caretMoves)
        assertNull(records.firstOrNull())
    }
}
