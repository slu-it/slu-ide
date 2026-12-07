package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markdown.editing.TextChange
import dev.sluide.editors.markdown.tables.Alignment
import dev.sluide.editors.markdown.tables.alignColumn
import dev.sluide.editors.markdown.tables.deleteColumn
import dev.sluide.editors.markdown.tables.deleteRow
import dev.sluide.editors.markdown.tables.formatTable
import dev.sluide.editors.markdown.tables.insertColumn
import dev.sluide.editors.markdown.tables.insertRow
import dev.sluide.editors.markdown.tables.sortByColumn
import dev.sluide.editors.markdown.tables.tableAt
import dev.sluide.textediting.TextPosition
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem

/**
 * An entry of the context menu's Table submenu (ADR 0206): an action with its [change] at a caret, or a submenu with
 * [children] (then [change] is null). [label] carries the reason when the entry is not [enabled].
 */
internal class TableMenuEntry(
    val label: String,
    val enabled: Boolean = true,
    val change: ((text: String, caret: Int) -> TextChange?)? = null,
    val children: List<TableMenuEntry> = emptyList(),
)

/**
 * The Table submenu for the [caret] in [text]: null when the caret is in no table; while the editor is not [editable]
 * one disabled "Table (not editable)" without children, as the Format submenu.
 */
internal fun tableMenu(
    text: String,
    caret: Int,
    editable: Boolean,
): TableMenuEntry? {
    val table = tableAt(text, caret) ?: return null
    if (!editable) return TableMenuEntry("Table (not editable)", enabled = false)
    // What the functions refuse (they return null there): the header and the delimiter row, the only column.
    val header = table.row < 0
    val onlyColumn = table.table.header.size == 1
    return TableMenuEntry(
        "Table",
        children =
            listOf(
                action("Insert Row Above") { t, c -> insertRow(t, c, above = true) },
                action("Insert Row Below") { t, c -> insertRow(t, c, above = false) },
                action("Insert Column Left") { t, c -> insertColumn(t, c, left = true) },
                action("Insert Column Right") { t, c -> insertColumn(t, c, left = false) },
                action("Delete Row", "header".takeIf { header }, ::deleteRow),
                action("Delete Column", "only column".takeIf { onlyColumn }, ::deleteColumn),
                TableMenuEntry(
                    "Align Column",
                    children =
                        listOf(
                            inPlace("Left") { t, c -> alignColumn(t, c, Alignment.LEFT) },
                            inPlace("Center") { t, c -> alignColumn(t, c, Alignment.CENTER) },
                            inPlace("Right") { t, c -> alignColumn(t, c, Alignment.RIGHT) },
                        ),
                ),
                TableMenuEntry(
                    "Sort by Column",
                    children =
                        listOf(
                            inPlace("Ascending") { t, c -> sortByColumn(t, c, descending = false) },
                            inPlace("Descending") { t, c -> sortByColumn(t, c, descending = true) },
                        ),
                ),
                inPlace("Format Table", ::formatTable),
            ),
    )
}

private fun action(
    label: String,
    refused: String? = null,
    change: (text: String, caret: Int) -> TextChange?,
) = TableMenuEntry(if (refused == null) label else "$label ($refused)", refused == null, change)

/** An action that keeps the caret at its place in its cell's text, as moving it is not its point. */
private fun inPlace(
    label: String,
    change: (text: String, caret: Int) -> TextChange?,
) = action(label) { text, caret -> change(text, caret)?.keepingPlaceInCell(text, caret) }

/** The Table submenu of [editor]'s context menu opened at [target], empty when the caret is in no table. FX thread. */
internal fun tableMenuItems(
    editor: ExtensibleCodeEditor,
    target: EditorMenuTarget,
): List<MenuItem> {
    val caret = editor.offsetOf(TextPosition(target.line, target.column))
    val entry = tableMenu(editor.text, caret, editor.canApplyEdits) ?: return emptyList()
    return listOf(
        menuItem(entry) { change ->
            change(editor.text, caret)?.let {
                editor.applyEdits(it.edits, it.selection)
            }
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
