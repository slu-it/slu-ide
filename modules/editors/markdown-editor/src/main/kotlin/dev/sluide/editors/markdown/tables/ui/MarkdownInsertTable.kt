package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markdown.tables.newTable
import dev.sluide.editors.markupediting.showInsertTablePopup
import javafx.scene.Node

/** The Insert Table hook of Markdown (ADR 0206): markup-editing's size popup, inserting [insertNewTable]'s table. */
internal fun showMarkdownInsertTablePopup(
    editor: ExtensibleCodeEditor,
    anchor: Node,
) = showInsertTablePopup(editor, anchor) { columns, bodyRows -> insertNewTable(editor, columns, bodyRows) }

/**
 * Inserts a Markdown table of [columns] × [bodyRows] at [editor]'s caret ([newTable]) as one undo step, with the first
 * header cell's text selected.
 */
internal fun insertNewTable(
    editor: ExtensibleCodeEditor,
    columns: Int,
    bodyRows: Int,
) {
    val change = newTable(editor.text, editor.caretOffset, bodyRows, columns)
    editor.applyEdits(change.edits, change.selection)
}
