package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.markdown.editing.TextChange
import dev.sluide.editors.markdown.tables.scanTables
import dev.sluide.editors.markdown.tables.splitRow
import javafx.scene.control.IndexRange

/**
 * Where [caret] is in the text of its table cell, clamped to that text (trimmed, as the table functions keep it): 0 in
 * the padding before it or outside a table, its length in the padding after it. 0 in the delimiter row, whose dashes
 * are no text: the actions put such a caret into the header cell.
 */
internal fun placeInCell(
    text: String,
    caret: Int,
): Int {
    val scanned = scanTables(text).firstOrNull { caret in it.location.start..it.location.end } ?: return 0
    val index = scanned.lines.indexOfLast { it.start <= caret }
    if (index == 1) return 0
    val line = scanned.lines[index]
    val cells = splitRow(text, line.contentStart, line.end).cells
    val cell = cells.indexOfFirst { caret <= it.rawEnd }.let { if (it < 0) cells.lastIndex else it }
    // A cell's text starts after the pipe before it (or the row's content start), its leading whitespace skipped.
    var start =
        if (cell > 0) {
            cells[cell - 1].rawEnd + 1
        } else if (text.startsWith("|", line.contentStart)) {
            line.contentStart + 1
        } else {
            line.contentStart
        }
    while (start < cells[cell].rawEnd && text[start].isWhitespace()) start++
    return (caret - start).coerceIn(0, cells[cell].text.length)
}

/**
 * This change with the caret at the same place in its cell's text as [caret] had in [text], for actions that keep the
 * caret in its cell and the cell's text as it is (Format Table, Align Column, Sort by Column), where moving the caret
 * is not the point: they put it at the start of the cell's text.
 */
internal fun TextChange.keepingPlaceInCell(
    text: String,
    caret: Int,
): TextChange {
    val at = selection.start + placeInCell(text, caret)
    return copy(selection = IndexRange(at, at))
}
