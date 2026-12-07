package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markdown.MarkdownRenderer
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.node.Heading
import org.commonmark.node.Node
import org.commonmark.node.Paragraph

/*
 * Recognising GFM tables in the source (ADR 0206). The tables are the `TableBlock`s of the preview's own parse
 * (`MarkdownRenderer.parse` with front matter, so the editor formats exactly what the preview shows as a table: fenced
 * and indented code, HTML blocks, headings, under-indented list lines are never tables). Its source spans give each
 * table line and the offset where its content starts; what stands before that stays as written (indentation, quote
 * markers, list markers, tabs). Parsing the whole text costs a few milliseconds per megabyte on each call.
 *
 * What this file adds to it:
 * - Cells are split like commonmark-java does: a `|` directly after a backslash is no separator, any other is, also
 *   inside code spans. A first and last pipe of a row are borders.
 * - Rows with more cells than the header widen the table (the header gets empty cells) so that no text is lost
 *   (the preview drops those cells); rows with fewer cells are padded. Line breaks are `\n`.
 */

internal class Cell(
    val text: String,
    val rawEnd: Int,
)

internal class RowSplit(
    val cells: List<Cell>,
    val hasSeparator: Boolean,
)

/**
 * Splits the row text [start] to [end] (prefix already cut off) into trimmed cells; the first and last pipe of the
 * row are borders, not separators between cells. [Cell.rawEnd] is the offset of the pipe after the cell.
 */
internal fun splitRow(
    text: String,
    start: Int,
    end: Int,
): RowSplit {
    val seps = ArrayList<Int>()
    for (i in start until end) {
        if (text[i] == '|' && (i == start || text[i - 1] != '\\')) seps.add(i)
    }
    if (seps.isEmpty()) return RowSplit(listOf(Cell(text.substring(start, end).trim(), end)), false)
    var last = end - 1
    while (last >= start && text[last].isWhitespace()) last--
    val dropFirst = start == seps.first()
    val dropLast = last == seps.last()
    val cells = ArrayList<Cell>()
    var pieceStart = start
    for (k in 0..seps.size) {
        val pieceEnd = if (k < seps.size) seps[k] else end
        val skipped = (k == 0 && dropFirst) || (k == seps.size && dropLast)
        if (!skipped) cells.add(Cell(text.substring(pieceStart, pieceEnd).trim(), pieceEnd))
        pieceStart = pieceEnd + 1
    }
    return RowSplit(cells, true)
}

/** A line of a table: where it starts, where its content (after the prefix) starts, where it ends. */
internal class TableLine(
    val start: Int,
    val contentStart: Int,
    val end: Int,
)

/** A table with the lines it spans. */
internal class ScannedTable(
    val location: TableLocation,
    val lines: List<TableLine>,
)

private fun alignmentOf(table: TableBlock): List<Alignment?> {
    val head = table.firstChild as TableHead
    val cells = ArrayList<Alignment?>()
    var cell: Node? = head.firstChild.firstChild
    while (cell != null) {
        cells.add(
            when ((cell as TableCell).alignment) {
                TableCell.Alignment.LEFT -> Alignment.LEFT
                TableCell.Alignment.CENTER -> Alignment.CENTER
                TableCell.Alignment.RIGHT -> Alignment.RIGHT
                null -> null
            },
        )
        cell = cell.next
    }
    return cells
}

private fun scanned(
    text: String,
    block: TableBlock,
): ScannedTable {
    val lines =
        block.sourceSpans.map { span ->
            val lineStart = text.lastIndexOf('\n', span.inputIndex - 1) + 1
            val lineEnd = text.indexOf('\n', span.inputIndex).let { if (it < 0) text.length else it }
            var contentStart = span.inputIndex
            while (contentStart < lineEnd && (text[contentStart] == ' ' || text[contentStart] == '\t')) contentStart++
            TableLine(lineStart, contentStart, lineEnd)
        }
    val rows = lines.map { splitRow(text, it.contentStart, it.end).cells.map { cell -> cell.text } }
    val aligned = alignmentOf(block)
    var columns = maxOf(1, rows[0].size)
    for (row in rows.drop(2)) columns = maxOf(columns, row.size)
    val table =
        MarkdownTable(
            header = List(columns) { rows[0].getOrElse(it) { "" } },
            alignments = List(columns) { aligned.getOrNull(it) },
            rows = rows.drop(2).map { row -> List(columns) { row.getOrElse(it) { "" } } },
        )
    val prefixes = lines.map { text.substring(it.start, it.contentStart) }
    return ScannedTable(
        TableLocation(lines.first().start, lines.last().end, prefixes[1], table, -1, 0, prefixes),
        lines,
    )
}

/** Every table of [text] in order; [TableLocation.row] and [TableLocation.column] are placeholders. */
internal fun scanTables(text: String): List<ScannedTable> {
    val result = ArrayList<ScannedTable>()
    val pending = ArrayDeque<Node>()
    pending.add(MarkdownRenderer.parse(text, frontMatter = true))
    while (pending.isNotEmpty()) {
        val node = pending.removeLast()
        if (node is TableBlock) {
            result.add(scanned(text, node))
        } else if (node !is Paragraph && node !is Heading) {
            var child = node.lastChild
            while (child != null) {
                pending.add(child)
                child = child.previous
            }
        }
    }
    return result
}

private fun blankLine(
    text: String,
    start: Int,
    end: Int,
): Boolean = (start until end).all { text[it].isWhitespace() }

/**
 * Whether the non-blank lines from the run's start down to the end of [offset]'s line contain a pipe. Every line of a
 * table is its header line or below it, and the parser only takes a header line with a pipe, so a caret in a table
 * has one in that stretch (a caret where it has none is in no table; one that has a pipe may still be in none).
 */
private fun runHasPipe(
    text: String,
    offset: Int,
): Boolean {
    if (offset < 0 || offset > text.length) return false
    var start = text.lastIndexOf('\n', offset - 1) + 1
    while (start > 0) {
        val previous = text.lastIndexOf('\n', start - 2) + 1
        if (blankLine(text, previous, start - 1)) break
        start = previous
    }
    val end = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
    val pipe = text.indexOf('|', start)
    return pipe in start until end
}

/** The table that contains [offset] (also its very end) with the cell there, or null. */
internal fun tableAt(
    text: String,
    offset: Int,
): TableLocation? {
    if (!runHasPipe(text, offset)) return null
    val found = scanTables(text).firstOrNull { offset in it.location.start..it.location.end } ?: return null
    val lineIndex = found.lines.indexOfLast { it.start <= offset }
    val line = found.lines[lineIndex]
    val cells = splitRow(text, line.contentStart, line.end).cells
    val column = cells.indexOfFirst { offset <= it.rawEnd }.let { if (it < 0) cells.lastIndex else it }
    return found.location.copy(
        row = if (lineIndex < 2) -1 - lineIndex else lineIndex - 2,
        column = column.coerceIn(0, found.location.table.header.size - 1),
    )
}

/**
 * A line's prefix, for [newTable] (the lines there are not a table yet): the [length] of its quote markers,
 * indentation and list marker, and where the list marker starts ([markerStart], an offset in the text, or -1).
 */
internal class LinePrefix(
    val length: Int,
    val markerStart: Int,
)

internal fun linePrefix(
    text: String,
    start: Int,
    end: Int,
): LinePrefix {
    var i = start
    while (true) {
        var j = i
        while (j < end && text[j] == ' ') j++
        if (j < end && text[j] == '>') {
            i = j + 1
        } else {
            i = j
            break
        }
    }
    val marker = markerEnd(text, i, end)
    if (marker > i) return LinePrefix(marker - start, i)
    return LinePrefix(i - start, -1)
}

private fun markerEnd(
    text: String,
    from: Int,
    end: Int,
): Int {
    var j = from
    if (j < end && (text[j] == '-' || text[j] == '*' || text[j] == '+')) {
        j++
    } else {
        var digits = 0
        while (j < end && text[j] in '0'..'9' && digits < 9) {
            j++
            digits++
        }
        if (digits == 0 || j >= end || (text[j] != '.' && text[j] != ')')) return from
        j++
    }
    if (j < end && text[j] != ' ') return from
    while (j < end && text[j] == ' ') j++
    return j
}

/**
 * The prefix of the line [start] to [end] as written; a list marker alone on its line gets the space its content
 * needs.
 */
internal fun writtenPrefix(
    text: String,
    start: Int,
    end: Int,
): String {
    val prefix = linePrefix(text, start, end)
    val raw = text.substring(start, start + prefix.length)
    return if (prefix.markerStart >= 0 && !raw.endsWith(' ')) "$raw " else raw
}

/** What follows the indentation of the line [start] to [end] with the list marker (if any) as spaces. */
internal fun continuationPrefix(
    text: String,
    start: Int,
    end: Int,
): String {
    val prefix = linePrefix(text, start, end)
    val raw = writtenPrefix(text, start, end)
    if (prefix.markerStart < 0) return raw
    val markerAt = prefix.markerStart - start
    return raw.substring(0, markerAt) + " ".repeat(raw.length - markerAt)
}
