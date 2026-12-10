package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.DocLine
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.lineIndexAt
import dev.sluide.editors.markupediting.showInsertTablePopup
import dev.sluide.editors.markupediting.splitLines
import javafx.scene.Node
import javafx.scene.control.IndexRange

/** The Insert Table hook of AsciiDoc (ADR 0212): markup-editing's size popup, inserting [newTable]'s table. */
internal fun showAsciidocInsertTablePopup(
    editor: ExtensibleCodeEditor,
    anchor: Node,
) = showInsertTablePopup(editor, anchor) { columns, bodyRows -> insertNewTable(editor, columns, bodyRows) }

/** Inserts an AsciiDoc table of [columns] × [bodyRows] at [editor]'s caret ([newTable]) as one undo step. */
internal fun insertNewTable(
    editor: ExtensibleCodeEditor,
    columns: Int,
    bodyRows: Int,
) {
    val change = newTable(editor.text, editor.caretOffset, bodyRows, columns)
    editor.applyEdits(change.edits, change.selection)
}

private fun DocLine.isBlank(text: String) = of(text).isBlank()

/**
 * The change that inserts a table of [columns] and [bodyRows] under a header row at [caret] in [text]: on its own
 * lines with a blank line around it (it replaces a blank caret line, else goes behind the caret's line), with the
 * caret in its first header cell.
 */
internal fun newTable(
    text: String,
    caret: Int,
    bodyRows: Int,
    columns: Int,
): TextChange {
    val grid = Grid(columns, true, List(bodyRows + 1) { List(columns) { Cell.EMPTY } })
    val block = render(normalisedAttributes(emptyList(), grid, columns, 0), grid)
    val lines = splitLines(text)
    val index = lineIndexAt(lines, caret)
    val line = lines[index]
    val after = if (index == lines.lastIndex || lines[index + 1].isBlank(text)) "" else "\n"
    val edit: OffsetEdit
    val blockStart: Int
    if (line.isBlank(text)) {
        val before = if (index == 0 || lines[index - 1].isBlank(text)) "" else "\n"
        edit = OffsetEdit(line.start, line.end, before + block.text + after)
        blockStart = line.start + before.length
    } else {
        edit = OffsetEdit(line.end, line.end, "\n\n" + block.text + after)
        blockStart = line.end + 2
    }
    val first = blockStart + block.cellStarts[0][0]
    return TextChange(listOf(edit), IndexRange(first, first))
}
