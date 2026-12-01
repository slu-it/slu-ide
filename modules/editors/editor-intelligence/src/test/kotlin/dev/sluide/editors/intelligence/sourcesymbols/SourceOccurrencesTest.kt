package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.StyledRange
import dev.sluide.editors.intelligence.ManualDelays
import dev.sluide.editors.intelligence.OverlayEditor
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.navigation.OCCURRENCE_LAYER
import dev.sluide.editors.intelligence.navigation.OccurrenceModel
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

/**
 * The occurrences of a source's symbol: which places are marked and how, and the host that asks the source when the
 * caret rests on a word. The source's thread and the way back are queues run by hand.
 */
class SourceOccurrencesTest {
    private val write = "ci-occurrence-write"
    private val read = "ci-occurrence-read"

    private fun range(start: Int) = SourceRange(start, start + 1)

    @Test
    fun `the definition is a write, the usages are reads, in the text's order, each place once`() {
        val alias = SourceSymbol("x", range(12), range(4), listOf(range(18), range(12)), true)
        assertEquals(
            listOf(StyledRange(4, 5, write), StyledRange(12, 13, read), StyledRange(18, 19, read)),
            occurrenceRanges(alias),
        )

        val anchor = alias.copy(nameRange = range(4))
        assertEquals(occurrenceRanges(alias), occurrenceRanges(anchor), "the name on the definition is not read too")
    }

    @Test
    fun `a name that is neither the definition nor a usage is a read, and no definition marks none`() {
        val alone = SourceSymbol("x", range(12), null, emptyList(), false)
        assertEquals(listOf(StyledRange(12, 13, read)), occurrenceRanges(alone))
    }

    @Test
    fun `the caret resting on a word asks the source and shows its places, following edits, until it leaves`() {
        val editor = OverlayEditor(Path.of("/p/a.yml"), "a: &x 1\nb: *x\n")
        val tasks = ArrayDeque<Runnable>()
        val symbols = SymbolEditor(editor, FakeSymbolSource(), tasks::addLast, Runnable::run) { _, _ -> }
        val host = SourceOccurrenceHost(editor, symbols)
        val delays = ManualDelays()
        val model = OccurrenceModel(host, 300.milliseconds, delays::schedule)

        model.caretMoved(1)
        delays.takeAll().forEach { it() }
        tasks.removeFirstOrNull()?.run()
        assertEquals(emptyList(), editor.layers[OCCURRENCE_LAYER], "no symbol at `a`: nothing shows")

        model.caretMoved(13)
        delays.takeAll().forEach { it() }
        tasks.removeFirstOrNull()?.run()
        assertEquals(listOf(StyledRange(4, 5, write), StyledRange(12, 13, read)), editor.layers[OCCURRENCE_LAYER])
        assertEquals(12 until 13, host.wordAt(13), "the word the caret ends, as in a bound editor")

        model.caretMoved(10)
        assertEquals(emptyList(), editor.layers[OCCURRENCE_LAYER])
    }

    @Test
    fun `the caret moving within a shown name, also across a non-word character, keeps the places and asks nothing`() {
        // The anchor `default-env` at 4, its alias at 22; `env` of the alias at 30.
        val editor = OverlayEditor(Path.of("/p/a.yml"), "a: &default-env 1\nb: *default-env\n")
        val name = SourceRange(22, 33)
        val alias = SourceSymbol("default-env", name, SourceRange(4, 15), listOf(name), true)
        val source = FakeSymbolSource().apply { answer = { offset -> alias.takeIf { offset in 22..33 } } }
        val symbols = SymbolEditor(editor, source, Runnable::run, Runnable::run) { _, _ -> }
        val host = SourceOccurrenceHost(editor, symbols)
        val delays = ManualDelays()
        val model = OccurrenceModel(host, 300.milliseconds, delays::schedule)
        // An edit before: the places shown are of the text after it.
        editor.edit(0, 0, "")
        model.caretMoved(24)
        delays.takeAll().forEach { it() }
        val shown = listOf(StyledRange(4, 15, write), StyledRange(22, 33, read))
        assertEquals(shown, editor.layers[OCCURRENCE_LAYER])

        // Within the alias, the anchor's first character, right after the anchor's name.
        for (offset in listOf(31, 4, 15)) model.caretMoved(offset)
        assertEquals(0, delays.count, "nothing asked again")
        assertEquals(shown, editor.layers[OCCURRENCE_LAYER])
        assertEquals(1, editor.overlayCalls[OCCURRENCE_LAYER], "not cleared meanwhile")

        editor.edit(0, 0, "")
        assertEquals(
            30 until 33,
            host.wordAt(31),
            "after an edit the word at the caret again, as the places may be off",
        )
        model.caretMoved(17)
        assertEquals(emptyList(), editor.layers[OCCURRENCE_LAYER], "leaving the name clears them")
    }
}
