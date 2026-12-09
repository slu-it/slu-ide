package dev.sluide.editors.markupediting

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markupediting.tables.InsertTablePopup
import javafx.scene.Node

/**
 * The Insert Table popup of a markup format (ADR 0206, 0211): opens the size grid for [editor] at [anchor] (the Table
 * button, or the editor's text area, then at the caret). Enter or a click closes it and calls [insert] with the size
 * picked, columns × body rows under a header row (each 1 to 10), with the editor's focus back; the format inserts its
 * table at the caret. Nothing opens while the editor cannot be edited or the anchor is in no shown window. FX thread.
 */
fun showInsertTablePopup(
    editor: ExtensibleCodeEditor,
    anchor: Node,
    insert: (columns: Int, bodyRows: Int) -> Unit,
) {
    if (editor.canApplyEdits) InsertTablePopup(editor, insert).show(anchor)
}
