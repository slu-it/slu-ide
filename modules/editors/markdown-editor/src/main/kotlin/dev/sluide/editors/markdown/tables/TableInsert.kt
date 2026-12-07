package dev.sluide.editors.markdown.tables

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markdown.editing.TextChange
import javafx.scene.control.IndexRange

private fun lineBlank(
    text: String,
    start: Int,
    end: Int,
): Boolean = start + linePrefix(text, start, end).length >= end

/**
 * A new table of [rows] body rows (at least 1) and [columns] columns (at least 1), headers `Column 1`..., formatted,
 * with a blank line (a bare quote marker in a quote) around it where a neighbour line is not blank. On a blank
 * caret line it takes the line's place and keeps its prefix (`> `, a list marker); on a line with text it goes after
 * that line, with the quote marker or list content indent; with the caret in a table, after the table. The first
 * header cell's text is selected.
 */
internal fun newTable(
    text: String,
    caret: Int,
    rows: Int,
    columns: Int,
): TextChange {
    val width = columns.coerceAtLeast(1)
    val table =
        MarkdownTable(
            header = List(width) { "Column ${it + 1}" },
            alignments = List(width) { null },
            rows = List(rows.coerceAtLeast(1)) { List(width) { "" } },
        )
    val layout = layoutLines(table)
    val at = caret.coerceIn(0, text.length)
    val inTable = tableAt(text, at)
    val lineStart = text.lastIndexOf('\n', at - 1) + 1
    val lineEnd = inTable?.end ?: text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
    val prefix = inTable?.prefix ?: continuationPrefix(text, lineStart, lineEnd)
    val separator = prefix.trimEnd()
    val previousBlank =
        lineStart == 0 || lineBlank(text, text.lastIndexOf('\n', lineStart - 2) + 1, lineStart - 1)
    val nextStart = lineEnd + 1
    val nextBlank =
        lineEnd >= text.length ||
            lineBlank(text, nextStart, text.indexOf('\n', nextStart).let { if (it < 0) text.length else it })
    val first = layout.cells[0][0]
    return if (lineBlank(text, lineStart, lineEnd)) {
        val own = writtenPrefix(text, lineStart, lineEnd)
        val rendered = render(layout, listOf(own) + List(layout.lines.size - 1) { prefix })
        val before = if (previousBlank) "" else "$separator\n"
        val after = if (nextBlank) "" else "\n$separator"
        val base = lineStart + before.length + rendered.contentStarts[0]
        TextChange(
            listOf(OffsetEdit(lineStart, lineEnd, before + rendered.text + after)),
            IndexRange(base + first.first, base + first.last + 1),
        )
    } else {
        val rendered = render(layout, List(layout.lines.size) { prefix })
        val before = "\n$separator\n"
        val after = if (nextBlank) "" else "\n$separator"
        val base = lineEnd + before.length + rendered.contentStarts[0]
        TextChange(
            listOf(OffsetEdit(lineEnd, lineEnd, before + rendered.text + after)),
            IndexRange(base + first.first, base + first.last + 1),
        )
    }
}

/**
 * [text] with every table (only those that touch [range] when given) formatted, or null when that changes nothing.
 * The tables are the ones [tableAt] finds; text outside them is kept.
 */
internal fun reformatTables(
    text: String,
    range: IndexRange?,
): String? {
    val tables =
        scanTables(text).filter {
            range == null ||
                (it.location.start <= range.end && range.start <= it.location.end)
        }
    val out = StringBuilder()
    var position = 0
    for (scanned in tables) {
        val location = scanned.location
        out.append(text, position, location.start)
        out.append(render(layoutLines(location.table), location.prefixes).text)
        position = location.end
    }
    out.append(text, position, text.length)
    val result = out.toString()
    return if (result == text) null else result
}
