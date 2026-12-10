package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.textediting.TextPosition
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem

/**
 * An entry of the context menu's Table submenu (ADR 0212): an action with its [change] at a caret, or a submenu with
 * [children] (then [change] is null). [label] carries the reason when the entry is not [enabled].
 */
internal class TableMenuEntry(
    val label: String,
    val enabled: Boolean = true,
    val change: ((text: String, caret: Int) -> TextChange?)? = null,
    val children: List<TableMenuEntry> = emptyList(),
)

/**
 * The Table submenu for the [caret] in [text]: null when the caret is in no cell; one disabled entry while the editor is
 * not [editable] or the table has cell spans (the structural edits leave those as they are).
 */
internal fun tableMenu(
    text: String,
    caret: Int,
    editable: Boolean,
): TableMenuEntry? {
    val place = asciidocTableAt(text, caret)?.takeIf { it.cell >= 0 } ?: return null
    if (!editable) return TableMenuEntry("Table (not editable)", enabled = false)
    if (place.table.readOnly) return TableMenuEntry("Table (${place.table.readOnlyReason})", enabled = false)
    // What the functions refuse (they return null there): the header, the only row, the only column.
    val table = place.table
    val header = table.header && place.cell < table.columns
    return TableMenuEntry(
        "Table",
        children =
            listOf(
                action("Insert Row Above", "header".takeIf { header }) { t, c -> insertRow(t, c, above = true) },
                action("Insert Row Below") { t, c -> insertRow(t, c, above = false) },
                action("Insert Column Left") { t, c -> insertColumn(t, c, left = true) },
                action("Insert Column Right") { t, c -> insertColumn(t, c, left = false) },
                action(
                    "Delete Row",
                    if (header) "header" else "only row".takeIf { table.rows.size == 1 },
                    ::deleteRow,
                ),
                action("Delete Column", "only column".takeIf { table.columns == 1 }, ::deleteColumn),
                TableMenuEntry(
                    "Sort by Column",
                    children =
                        listOf(
                            action("Ascending") { t, c -> sortByColumn(t, c, descending = false) },
                            action("Descending") { t, c -> sortByColumn(t, c, descending = true) },
                        ),
                ),
                action("Format Table", null, ::formatTable),
            ),
    )
}

private fun action(
    label: String,
    refused: String? = null,
    change: (text: String, caret: Int) -> TextChange?,
) = TableMenuEntry(if (refused == null) label else "$label ($refused)", refused == null, change)

/** The Table submenu of [editor]'s context menu opened at [target], empty when the caret is in no table. FX thread. */
internal fun tableMenuItems(
    editor: ExtensibleCodeEditor,
    target: EditorMenuTarget,
): List<MenuItem> {
    val caret = editor.offsetOf(TextPosition(target.line, target.column))
    val entry = tableMenu(editor.text, caret, editor.canApplyEdits) ?: return emptyList()
    return listOf(
        menuItem(entry) { change ->
            change(editor.text, caret)?.let { editor.applyEdits(it.edits, it.selection) }
        },
    )
}

private fun menuItem(
    entry: TableMenuEntry,
    apply: ((String, Int) -> TextChange?) -> Unit,
): MenuItem {
    val change = entry.change
    val item =
        if (change == null) {
            Menu(entry.label).apply { items += entry.children.map { menuItem(it, apply) } }
        } else {
            MenuItem(entry.label).apply { setOnAction { apply(change) } }
        }
    return item.apply { isDisable = !entry.enabled }
}
