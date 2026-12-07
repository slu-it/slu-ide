package dev.sluide.editors.markdown.tables

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markdown.editing.TextChange
import javafx.scene.control.IndexRange

/*
 * The editing actions on the table at the caret (ADR 0206). Each returns null when the caret is in no table (or the
 * action is refused) and otherwise one edit that replaces the whole table by its formatted form (no edit when that is
 * the text already), and the selection after it. Decisions:
 * - The delimiter row counts as the header row for navigation and for inserting rows (a row inserted "above" the
 *   header becomes the first body row).
 * - Every line keeps the prefix it was written with (indentation, quote marker, list marker, tab); a row that is
 *   inserted takes the prefix of the line before it (the first body row that of the header line, or of the delimiter
 *   row when the header line starts with a list marker).
 * - Navigation selects the whole text of the target cell (a caret at the start of an empty one); structure edits put a
 *   caret at the start of the cell text. A caret in an empty cell sits right after `| `.
 * - Inserting a row or column moves into the new one (same column / same row); deleting moves to the row now at that
 *   index (the one above for the last, the header when none is left) or the column now at that index.
 */

private class Target(
    val table: MarkdownTable,
    val row: Int,
    val column: Int,
    val select: Boolean = false,
    val prefixes: List<String>? = null,
)

/** The [text] of a layout with prefixes, and the offsets in it of the first character after each line's prefix. */
internal class Rendered(
    val text: String,
    val contentStarts: List<Int>,
)

internal fun render(
    layout: TableLayout,
    prefixes: List<String>,
): Rendered {
    val out = StringBuilder()
    val starts = ArrayList<Int>()
    for ((index, line) in layout.lines.withIndex()) {
        if (index > 0) out.append('\n')
        out.append(prefixes[index])
        starts.add(out.length)
        out.append(line)
    }
    return Rendered(out.toString(), starts)
}

/** Formats [location]'s table with [table] in its place, selecting in the cell [row] (-1 header) and [column]. */
private fun replaceTable(
    text: String,
    location: TableLocation,
    target: Target,
): TextChange {
    val layout = layoutLines(target.table)
    val rendered = render(layout, target.prefixes ?: location.prefixes)
    val line = if (target.row < 0) 0 else target.row + 2
    val range = layout.cells[line][target.column]
    val base = location.start + rendered.contentStarts[line]
    val selection =
        if (target.select) {
            IndexRange(base + range.first, base + range.last + 1)
        } else {
            IndexRange(base + range.first, base + range.first)
        }
    val unchanged = rendered.text == text.substring(location.start, location.end)
    val edits = if (unchanged) emptyList() else listOf(OffsetEdit(location.start, location.end, rendered.text))
    return TextChange(edits, selection)
}

private fun act(
    text: String,
    caret: Int,
    action: (TableLocation) -> Target?,
): TextChange? {
    val location = tableAt(text, caret) ?: return null
    val target = action(location) ?: return null
    return replaceTable(text, location, target)
}

private fun emptyRow(table: MarkdownTable) = List(table.header.size) { "" }

private fun TableLocation.headerAwareRow() = row.coerceAtLeast(-1)

/** Formats the table at the caret, which stays in its cell. */
internal fun formatTable(
    text: String,
    caret: Int,
): TextChange? = act(text, caret) { Target(it.table, it.headerAwareRow(), it.column) }

internal fun nextCell(
    text: String,
    caret: Int,
): TextChange? =
    act(text, caret) { location ->
        val table = location.table
        val row = location.headerAwareRow()
        val column = location.column
        when {
            column + 1 < table.header.size -> {
                Target(table, row, column + 1, select = true)
            }

            row + 1 < table.rows.size -> {
                Target(table, row + 1, 0, select = true)
            }

            else -> {
                val appended = withRowAt(location, table.rows.size)
                Target(appended.table, appended.row, 0, select = true, prefixes = appended.prefixes)
            }
        }
    }

internal fun previousCell(
    text: String,
    caret: Int,
): TextChange? =
    act(text, caret) { location ->
        val table = location.table
        val row = location.headerAwareRow()
        when {
            location.column > 0 -> Target(table, row, location.column - 1, select = true)
            row >= 0 -> Target(table, row - 1, table.header.size - 1, select = true)
            else -> Target(table, -1, 0, select = true)
        }
    }

private fun withRowAt(
    location: TableLocation,
    index: Int,
): Target {
    val table = location.table
    val rows = table.rows.toMutableList().apply { add(index, emptyRow(table)) }
    val after = if (index == 0) 0 else index + 1
    val own = location.prefixes[after]
    val inherited = if (own.any { it != ' ' && it != '\t' && it != '>' }) location.prefixes[1] else own
    val prefixes = location.prefixes.toMutableList().apply { add(index + 2, inherited) }
    return Target(table.copy(rows = rows), index, location.column, prefixes = prefixes)
}

/**
 * A new row below the caret's. With [leaveTableStartToEditor], null at the very start of the header line (the table's
 * start): Enter there is the editor's, it pushes the table down, a way to write above a table at the document's start.
 */
internal fun addRowBelow(
    text: String,
    caret: Int,
    leaveTableStartToEditor: Boolean = false,
): TextChange? =
    act(text, caret) { location ->
        if (leaveTableStartToEditor &&
            location.start == caret
        ) {
            null
        } else {
            withRowAt(location, location.headerAwareRow() + 1)
        }
    }

internal fun insertRow(
    text: String,
    caret: Int,
    above: Boolean,
): TextChange? =
    act(text, caret) { location ->
        withRowAt(location, if (above) location.headerAwareRow().coerceAtLeast(0) else location.headerAwareRow() + 1)
    }

internal fun insertColumn(
    text: String,
    caret: Int,
    left: Boolean,
): TextChange? =
    act(text, caret) { location ->
        val table = location.table
        val index = if (left) location.column else location.column + 1
        val widened =
            MarkdownTable(
                header = table.header.toMutableList().apply { add(index, "") },
                alignments = table.alignments.toMutableList().apply { add(index, null) },
                rows = table.rows.map { row -> row.toMutableList().apply { add(index, "") } },
            )
        Target(widened, location.headerAwareRow(), index)
    }

internal fun deleteRow(
    text: String,
    caret: Int,
): TextChange? =
    act(text, caret) { location ->
        if (location.row < 0) {
            null
        } else {
            val rows =
                location.table.rows
                    .toMutableList()
                    .apply { removeAt(location.row) }
            Target(location.table.copy(rows = rows), minOf(location.row, rows.size - 1), location.column)
        }
    }

internal fun deleteColumn(
    text: String,
    caret: Int,
): TextChange? =
    act(text, caret) { location ->
        val table = location.table
        if (table.header.size == 1) {
            null
        } else {
            val index = location.column
            val narrowed =
                MarkdownTable(
                    header = table.header.toMutableList().apply { removeAt(index) },
                    alignments = table.alignments.toMutableList().apply { removeAt(index) },
                    rows = table.rows.map { row -> row.toMutableList().apply { removeAt(index) } },
                )
            Target(narrowed, location.headerAwareRow(), minOf(index, narrowed.header.size - 1))
        }
    }

internal fun alignColumn(
    text: String,
    caret: Int,
    alignment: Alignment?,
): TextChange? =
    act(text, caret) { location ->
        val alignments =
            location.table.alignments
                .toMutableList()
                .apply { set(location.column, alignment) }
        Target(location.table.copy(alignments = alignments), location.headerAwareRow(), location.column)
    }

/** Numbers (as `BigDecimal` reads them, no thousands separators) before text; text ignores case. */
private fun compareCells(
    a: String,
    b: String,
): Int {
    val numberA = a.toBigDecimalOrNull()
    val numberB = b.toBigDecimalOrNull()
    return when {
        numberA != null && numberB != null -> numberA.compareTo(numberB)
        numberA != null -> -1
        numberB != null -> 1
        else -> String.CASE_INSENSITIVE_ORDER.compare(a, b)
    }
}

/** Sorts the body rows by the caret's column, stable; empty cells stay last in both directions. */
internal fun sortByColumn(
    text: String,
    caret: Int,
    descending: Boolean,
): TextChange? =
    act(text, caret) { location ->
        val rows = location.table.rows
        val column = location.column
        val sign = if (descending) -1 else 1
        val order =
            rows.indices.sortedWith { i, j ->
                val a = rows[i][column]
                val b = rows[j][column]
                when {
                    a.isEmpty() && b.isEmpty() -> 0
                    a.isEmpty() -> 1
                    b.isEmpty() -> -1
                    else -> sign * compareCells(a, b)
                }
            }
        val row = location.headerAwareRow()
        Target(location.table.copy(rows = order.map { rows[it] }), order.indexOf(row), column)
    }
