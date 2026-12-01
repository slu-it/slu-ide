package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.StyledRange
import dev.sluide.editors.intelligence.SourceRange
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.navigation.OCCURRENCE_LAYER
import dev.sluide.editors.intelligence.navigation.OccurrenceHost
import dev.sluide.editors.intelligence.navigation.occurrenceClass
import dev.sluide.editors.intelligence.navigation.wordAt
import org.eclipse.lsp4j.DocumentHighlightKind

/**
 * The occurrences of [symbol] as the occurrence layer shows them (ADR 0201), by start: its definition as a write, its
 * usages and its name (when it is neither) as reads, each place once.
 */
internal fun occurrenceRanges(symbol: SourceSymbol): List<StyledRange> {
    val definition = symbol.definition
    val written = listOfNotNull(definition).map { styled(it, DocumentHighlightKind.Write) }
    val read = (symbol.usages + symbol.nameRange).filter { it != definition }.distinct()
    return (written + read.map { styled(it, DocumentHighlightKind.Read) }).sortedBy { it.start }
}

private fun styled(
    range: SourceRange,
    kind: DocumentHighlightKind,
) = StyledRange(range.start, range.end, occurrenceClass(kind))

/**
 * The [OccurrenceHost] of an editor with a symbol source (ADR 0201): asked for the word at the caret as in a bound
 * editor, answered by the source ([SymbolEditor]) with [occurrenceRanges]. While places show for the text as it is, a
 * caret on one of them counts as on the word they were asked for, so moving within a name of non-word characters
 * (`default-env`) keeps them. FX thread.
 */
internal class SourceOccurrenceHost(
    private val editor: ExtensibleCodeEditor,
    private val symbols: SymbolEditor,
) : OccurrenceHost {
    /** The word last answered from the text, the one a question is asked for. */
    private var lastWord: IntRange? = null

    /** The places shown, the word they were asked for and the version of the text they are of. */
    private var shown: List<StyledRange> = emptyList()
    private var shownWord: IntRange? = null
    private var shownVersion = 0

    override fun wordAt(offset: Int): IntRange? {
        if (shownVersion == symbols.version && shown.any { offset in it.start..it.end }) return shownWord
        return editor.wordAt(offset, orBefore = true).also { lastWord = it }
    }

    override fun canAsk() = true

    override fun ask(
        offset: Int,
        done: (List<StyledRange>) -> Unit,
    ): AutoCloseable = symbols.ask(offset) { _, symbol -> done(symbol?.let(::occurrenceRanges).orEmpty()) }

    override fun show(ranges: List<StyledRange>) {
        shown = ranges
        shownWord = lastWord
        shownVersion = symbols.version
        editor.overlay(OCCURRENCE_LAYER, ranges, followEdits = true)
    }
}
