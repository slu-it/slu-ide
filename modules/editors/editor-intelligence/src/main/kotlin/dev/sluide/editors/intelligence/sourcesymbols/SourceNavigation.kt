package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceSymbol
import dev.sluide.editors.intelligence.navigation.TargetChooser
import dev.sluide.editors.intelligence.navigation.sortedUsages
import dev.sluide.editors.intelligence.navigation.wordAt

/** The note when the source knows no definition, as a server's empty answer says it. */
private const val NO_DECLARATION = "No declaration found"

/** The note when the symbol has no usages. */
private const val NO_USAGES = "No usages found"

/**
 * Go to definition and find usages in one editor with a symbol source (ADR 0201), as in a bound editor (ADR 0146): the
 * symbol at an offset is asked of the source ([SymbolEditor]); go to definition jumps to its definition, shows its
 * usages when the offset is on the definition itself, and notes "No declaration found" without one; find usages lists
 * the usages in the [chooser] (one is jumped to, none notes "No usages found"). One question at a time: a new one drops
 * the one on its way. FX thread.
 */
internal class SourceNavigation(
    private val editor: ExtensibleCodeEditor,
    private val symbols: SymbolEditor,
    private val chooser: TargetChooser,
) : AutoCloseable {
    /** The question on its way, if any. */
    private var asking: AutoCloseable? = null

    /** Goes to the definition of the symbol at [offset] (the caret, or where Shortcut was clicked). */
    fun goToDefinition(offset: Int) =
        ask(offset) { symbol ->
            val definition = symbol?.definition
            when {
                symbol == null -> chooser.note(wordAt(offset), NO_DECLARATION)
                definition == null -> chooser.note(nameOf(symbol), NO_DECLARATION)
                definition == symbol.nameRange -> usages(symbol)
                else -> symbols.moveTo(definition.start)
            }
        }

    /** Lists the usages of the symbol at [offset] (the caret). */
    fun findUsages(offset: Int) =
        ask(offset) { symbol ->
            if (symbol == null) chooser.note(wordAt(offset), NO_USAGES) else usages(symbol)
        }

    private fun ask(
        offset: Int,
        answered: (SourceSymbol?) -> Unit,
    ) {
        asking?.close()
        chooser.hide()
        asking = symbols.ask(offset) { _, symbol -> answered(symbol) }
    }

    /** Shows the usages of [symbol] (of the text as it is now), in the text's order; one is jumped to. */
    private fun usages(symbol: SourceSymbol) {
        val file = editor.file.value
        val positions = sortedUsages(symbol.usages.map { symbols.position(it.start) }, file)
        when (positions.size) {
            0 -> {
                chooser.note(nameOf(symbol), NO_USAGES)
            }

            1 -> {
                symbols.jump(positions.single())
            }

            else -> {
                chooser.choose(nameOf(symbol), positions)
            }
        }
    }

    /** Where a note or the list about [symbol] shows: at its name. */
    private fun nameOf(symbol: SourceSymbol) = symbol.nameRange.start until symbol.nameRange.end

    /** Where a note shows without a symbol: at the word at [offset], else at [offset] itself. */
    private fun wordAt(offset: Int) = editor.wordAt(offset, orBefore = true) ?: (offset until offset)

    /** Drops the question on its way and hides the list. */
    override fun close() {
        asking?.close()
        chooser.hide()
    }
}
