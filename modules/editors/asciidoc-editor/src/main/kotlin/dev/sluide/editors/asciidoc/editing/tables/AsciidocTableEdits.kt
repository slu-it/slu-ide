package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.TextChange
import javafx.scene.control.IndexRange
import java.math.BigDecimal

/** A cell to write: its [spec] (`a`, `^.^`; none for a span-free plain cell) and its [text] as it stands in the source. */
internal data class Cell(
    val spec: String,
    val text: String,
) {
    companion object {
        val EMPTY = Cell("", "")
    }
}

/** The rows of a table to write; [header] says that the first row is its header. */
internal class Grid(
    val columns: Int,
    val header: Boolean,
    val rows: List<List<Cell>>,
)

/**
 * The normalised [text] of a table: its opening fence line starts at [fenceStart], and the text of the cell of row and
 * column starts at `cellStarts[row][column]`.
 */
internal class Rendered(
    val text: String,
    val fenceStart: Int,
    val cellStarts: List<List<Int>>,
)

/** [this] table written in the normalised form, its columns as they are. */
internal fun AsciidocTable.normalised(): Rendered {
    val grid = grid()
    return render(normalisedAttributes(attributes, grid, columns, 0), grid)
}

/** The grid of [this] table; a table with an incomplete last row is read-only and never gets here. */
internal fun AsciidocTable.grid(): Grid = Grid(columns, header, rows.map { row -> row.map { Cell(it.spec, it.text) } })

/**
 * The attribute lines of a table that has [grid]'s shape after an edit that changed its columns from [oldColumns] by
 * inserting a column at [at] (more columns) or deleting the one at [at] (fewer): `cols` follows (an `N*` gets the new
 * N, a list gets or loses the entry at [at], a table without `cols` gets `N*`), and a header gets its `%header`: the
 * normalised form is a cell per line, which has no implicit header.
 */
internal fun normalisedAttributes(
    attributes: List<String>,
    grid: Grid,
    oldColumns: Int,
    at: Int,
): List<String> {
    var result = attributes
    val options = optionsOf(result)
    if (grid.header && "header" !in options) result = withBracketLine(result) { addOption(it, "header") }
    // A cell per line with a blank line behind the first is Asciidoctor's implicit header in a one-column table.
    if (!grid.header && grid.columns == 1 && grid.rows.size > 1 && "noheader" !in options) {
        result = withBracketLine(result) { addOption(it, "noheader") }
    }
    val cols = colsMatch(result)
    if (cols == null) return withBracketLine(result) { addAttribute(it, "cols=\"${grid.columns}*\"") }
    val (index, match) = cols
    val value = match.colsValue()
    val declared = expandCols(value).orEmpty()
    // A cols that gives no column (blank, 0) counts as none: it is replaced by the counted columns.
    if (grid.columns == oldColumns && declared.isNotEmpty()) return result
    val entries = declared.map { it.ifEmpty { "1" } }.toMutableList()
    val written =
        if (declared.isEmpty() || Regex("""\d+\*?""").matches(value.trim())) {
            "${grid.columns}*"
        } else {
            if (grid.columns > oldColumns) entries.add(at.coerceIn(0, entries.size), "1") else entries.removeAt(at)
            entries.joinToString(",")
        }
    val line = result[index]
    return result.toMutableList().also {
        it[index] = line.replaceRange(match.range, "cols=\"$written\"")
    }
}

private fun withBracketLine(
    attributes: List<String>,
    change: (String) -> String,
): List<String> {
    val index = attributes.indexOfLast { it.startsWith("[") && !it.startsWith("[[") }
    if (index < 0) return attributes + change("[]")
    return attributes.toMutableList().also { it[index] = change(it[index]) }
}

private fun addOption(
    line: String,
    option: String,
): String {
    val content = line.removePrefix("[").removeSuffix("]")
    val first = content.substringBefore(',')
    return if ('=' in first) "[%$option,$content]" else "[" + first + "%$option" + content.removePrefix(first) + "]"
}

private fun addAttribute(
    line: String,
    attribute: String,
): String {
    val content = line.removePrefix("[").removeSuffix("]")
    return "[" + content + (if (content.isEmpty()) "" else ",") + attribute + "]"
}

/** [attributes], the fences and the rows of [grid] in the normalised form: a cell per line, a blank line between rows. */
internal fun render(
    attributes: List<String>,
    grid: Grid,
): Rendered {
    val out = StringBuilder()
    attributes.forEach { out.append(it).append('\n') }
    val fenceStart = out.length
    out.append("|===")
    val starts = ArrayList<List<Int>>()
    for ((r, row) in grid.rows.withIndex()) {
        out.append(if (r == 0) "\n" else "\n\n")
        val rowStarts = ArrayList<Int>()
        for ((c, cell) in row.withIndex()) {
            if (c > 0) out.append('\n')
            out.append(cell.spec).append('|')
            if (cell.text.startsWith('\n')) {
                out.append(cell.text)
                rowStarts += out.length - cell.text.length + 1
            } else {
                out.append(' ')
                rowStarts += out.length
                out.append(cell.text)
            }
        }
        starts += rowStarts
    }
    out.append("\n|===")
    return Rendered(out.toString(), fenceStart, starts)
}

/** The change that replaces [place]'s table by [grid] (its attributes adjusted) with the caret [offset] into cell [row]/[column]. */
private fun TablePlace.write(
    grid: Grid,
    row: Int,
    column: Int,
    at: Int,
    offset: Int = 0,
): TextChange {
    val rendered = render(normalisedAttributes(table.attributes, grid, table.columns, at), grid)
    val caret = table.start + rendered.cellStarts[row][column] + offset
    return TextChange(listOf(OffsetEdit(table.start, table.end, rendered.text)), IndexRange(caret, caret))
}

/** The edit [change] makes at the cell at [caret]: null outside a cell, and for a table with spans. */
private fun act(
    text: String,
    caret: Int,
    change: TablePlace.(grid: Grid, row: Int, column: Int) -> TextChange?,
): TextChange? {
    val place = asciidocTableAt(text, caret) ?: return null
    if (place.cell < 0 || place.table.readOnly) return null
    val columns = place.table.columns
    return place.change(place.table.grid(), place.cell / columns, place.cell % columns)
}

private fun emptyRow(columns: Int) = List(columns) { Cell.EMPTY }

/** Inserts an empty row above or below the caret's; nothing above the header. The caret goes to its cell of the same column. */
internal fun insertRow(
    text: String,
    caret: Int,
    above: Boolean,
): TextChange? =
    act(text, caret) { grid, row, column ->
        if (above && grid.header && row == 0) return@act null
        val index = if (above) row else row + 1
        val rows = grid.rows.toMutableList().apply { add(index, emptyRow(grid.columns)) }
        write(Grid(grid.columns, grid.header, rows), index, column, column)
    }

/** Inserts an empty column left or right of the caret's, with an entry in `cols`. The caret goes to its cell of the same row. */
internal fun insertColumn(
    text: String,
    caret: Int,
    left: Boolean,
): TextChange? =
    act(text, caret) { grid, row, column ->
        val index = if (left) column else column + 1
        val rows = grid.rows.map { it.toMutableList().apply { add(index, Cell.EMPTY) } }
        write(Grid(grid.columns + 1, grid.header, rows), row, index, index)
    }

/** Deletes the caret's row, not the header and not the only row. The caret goes to the row that follows, or precedes. */
internal fun deleteRow(
    text: String,
    caret: Int,
): TextChange? =
    act(text, caret) { grid, row, column ->
        if ((grid.header && row == 0) || grid.rows.size == 1) return@act null
        val rows = grid.rows.filterIndexed { index, _ -> index != row }
        write(Grid(grid.columns, grid.header, rows), minOf(row, rows.lastIndex), column, column)
    }

/** Deletes the caret's column with its entry in `cols`, not the only one. The caret goes to the column that follows, or precedes. */
internal fun deleteColumn(
    text: String,
    caret: Int,
): TextChange? =
    act(text, caret) { grid, row, column ->
        if (grid.columns == 1) return@act null
        val rows = grid.rows.map { cells -> cells.filterIndexed { index, _ -> index != column } }
        write(Grid(grid.columns - 1, grid.header, rows), row, minOf(column, grid.columns - 2), column)
    }

/** Numbers (as `BigDecimal` reads them) before text; text ignores case. */
private fun compareCells(
    a: String,
    b: String,
): Int {
    val numberA: BigDecimal? = a.toBigDecimalOrNull()
    val numberB: BigDecimal? = b.toBigDecimalOrNull()
    return when {
        numberA != null && numberB != null -> numberA.compareTo(numberB)
        numberA != null -> -1
        numberB != null -> 1
        else -> String.CASE_INSENSITIVE_ORDER.compare(a, b)
    }
}

/** Sorts the body rows by the caret's column, stable; empty cells stay last in both directions. The caret stays in its cell's text. */
internal fun sortByColumn(
    text: String,
    caret: Int,
    descending: Boolean,
): TextChange? =
    act(text, caret) { grid, row, column ->
        val sign = if (descending) -1 else 1
        val firstBody = if (grid.header) 1 else 0
        val body = grid.rows.drop(firstBody)
        val order =
            body.indices.sortedWith { i, j ->
                val a = body[i][column].text.removePrefix("\n")
                val b = body[j][column].text.removePrefix("\n")
                when {
                    a.isEmpty() && b.isEmpty() -> 0
                    a.isEmpty() -> 1
                    b.isEmpty() -> -1
                    else -> sign * compareCells(a, b)
                }
            }
        val rows = grid.rows.take(firstBody) + order.map { body[it] }
        val moved = if (row < firstBody) row else firstBody + order.indexOf(row - firstBody)
        write(Grid(grid.columns, grid.header, rows), moved, column, column, offsetIn(table, cell, caret))
    }

/** Writes the table at the caret in the normalised form, the caret staying in its cell's text. */
internal fun formatTable(
    text: String,
    caret: Int,
): TextChange? =
    act(text, caret) { grid, row, column ->
        write(grid, row, column, column, offsetIn(table, cell, caret))
    }

/** Adds an empty row below the caret's, the caret going to its first cell: Enter in a cell. */
internal fun addRowBelow(
    text: String,
    caret: Int,
): TextChange? =
    act(text, caret) { grid, row, _ ->
        val rows = grid.rows.toMutableList().apply { add(row + 1, emptyRow(grid.columns)) }
        write(Grid(grid.columns, grid.header, rows), row + 1, 0, 0)
    }

/** How far [caret] is into the text of cell number [cell] of [table], within that text. */
internal fun offsetIn(
    table: AsciidocTable,
    cell: Int,
    caret: Int,
): Int = (caret - table.cells[cell].textStart).coerceIn(0, table.cells[cell].text.length)
