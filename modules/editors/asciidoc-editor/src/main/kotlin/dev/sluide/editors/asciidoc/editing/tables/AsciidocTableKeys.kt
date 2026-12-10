package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.asciidoc.editing.EditingKeysHook
import dev.sluide.editors.asciidoc.editing.isListItemLine
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.lineIndexAt
import dev.sluide.editors.markupediting.splitLines
import javafx.scene.control.IndexRange

/**
 * Tab, Shift+Tab and Enter in an AsciiDoc table (ADR 0212, "Tables"): the next cell's text is selected, the previous
 * cell's text, and Enter adds a row below. Null where the caret is in no cell, so that the list keys and then the editor
 * take the key. A selection counts as the caret at its end (the cell that Tab selected is the one the next Tab goes on
 * from) while it lies in one table; one that reaches out of it is left to the editor.
 */
internal object AsciidocTableKeys : EditingKeysHook {
    override fun enter(
        text: String,
        selection: IndexRange,
    ): TextChange? = atCaret(text, selection) { if (inAsciidocListItem(text, it)) null else addRowBelow(text, it) }

    /** Whether the caret's line is a list item inside an `a` (AsciiDoc) cell: the list keys' Enter, not a new row. */
    private fun inAsciidocListItem(
        text: String,
        caret: Int,
    ): Boolean {
        val cell = asciidocTableAt(text, caret)?.let { it.table.cells.getOrNull(it.cell) }
        if (cell == null || !cell.asciidoc) return false
        val lines = splitLines(text)
        return isListItemLine(lines[lineIndexAt(lines, caret)].of(text))
    }

    override fun tab(
        text: String,
        selection: IndexRange,
        outdent: Boolean,
    ): TextChange? =
        atCaret(text, selection) { caret ->
            val place = asciidocTableAt(text, caret)
            when {
                place == null || place.cell < 0 -> null
                outdent -> select(text, place, maxOf(place.cell - 1, 0))
                place.cell + 1 < place.table.cells.size -> select(text, place, place.cell + 1)
                else -> addRowBelow(text, caret)
            }
        }

    private fun select(
        text: String,
        place: TablePlace,
        cell: Int,
    ): TextChange {
        val target = place.table.cells[cell]
        var start = target.textStart
        // A text that starts on the line after its separator begins at that line's start: skip the indentation.
        if (target.text.startsWith('\n')) while (text[start].isWhitespace() && start < target.textEnd) start++
        return TextChange(emptyList(), IndexRange(start, target.textEnd))
    }

    private fun atCaret(
        text: String,
        selection: IndexRange,
        action: (caret: Int) -> TextChange?,
    ): TextChange? {
        if (selection.length > 0) {
            val place = asciidocTableAt(text, selection.end) ?: return null
            if (selection.start < place.table.start) return null
        }
        return action(selection.end)
    }
}
