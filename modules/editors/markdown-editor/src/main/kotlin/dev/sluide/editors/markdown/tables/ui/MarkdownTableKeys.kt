package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.markdown.editing.TableKeys
import dev.sluide.editors.markdown.editing.TextChange
import dev.sluide.editors.markdown.tables.addRowBelow
import dev.sluide.editors.markdown.tables.nextCell
import dev.sluide.editors.markdown.tables.previousCell
import dev.sluide.editors.markdown.tables.tableAt
import javafx.scene.control.IndexRange

/**
 * Tab, Shift+Tab and Enter in a Markdown table (ADR 0206): the next cell, the previous cell and a new row below, each
 * re-aligning the table in the same step. Null where the caret is in no table, so that the list keys and then the editor
 * take the key.
 */
internal object MarkdownTableKeys : TableKeys {
    override fun enter(
        text: String,
        selection: IndexRange,
    ): TextChange? =
        atCaret(text, selection) { caret ->
            // At the very start of the header line Enter is the editor's: it pushes the table down, a way to write
            // above a table at the document's start.
            if (tableAt(text, caret)?.start == caret) null else addRowBelow(text, caret)
        }

    override fun tab(
        text: String,
        selection: IndexRange,
    ): TextChange? = atCaret(text, selection) { nextCell(text, it) }

    override fun shiftTab(
        text: String,
        selection: IndexRange,
    ): TextChange? = atCaret(text, selection) { previousCell(text, it) }

    /**
     * [action] at the caret, the selection's end: `applyEdits` puts the caret there, so a cell that Tab selected is the
     * one the next Tab goes on from. A selection counts only while it lies in one table; one that reaches out of it is
     * left to the lists and the editor (Tab indents the selected lines).
     */
    private fun atCaret(
        text: String,
        selection: IndexRange,
        action: (caret: Int) -> TextChange?,
    ): TextChange? {
        if (selection.length > 0) {
            val table = tableAt(text, selection.end) ?: return null
            if (selection.start < table.start) return null
        }
        return action(selection.end)
    }
}
