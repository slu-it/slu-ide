package dev.sluide.editors.markdown.tables

/**
 * The formatted [lines] of a table (no prefix) and, per line and column, the range of the cell's text in it (none for
 * the delimiter row).
 */
internal class TableLayout(
    val lines: List<String>,
    val cells: List<List<IntRange>>,
)

private const val MIN_WIDTH = 3

/**
 * Lays [table] out as source: `| a | b |` with one space of padding, every column as wide as its widest cell (at
 * least 3 for the delimiter `---`; widths by [displayWidth]), the text of a cell aligned like its column (none
 * like left; a centre gap with an odd number of spaces puts the extra one right). An empty cell's range is empty at
 * the start of its cell, so a caret there sits right after `| `. Ragged rows are widened: cells the preview drops
 * become visible. A joined emoji (ZWJ sequence) counts as the sum of its parts, so its cell is misaligned (known).
 */
internal fun layoutLines(table: MarkdownTable): TableLayout {
    val columns = table.header.size
    val widths = IntArray(columns)
    for (column in 0 until columns) {
        var width = maxOf(MIN_WIDTH, displayWidth(table.header[column]))
        for (row in table.rows) width = maxOf(width, displayWidth(row.getOrElse(column) { "" }))
        widths[column] = width
    }
    val lines = ArrayList<String>()
    val ranges = ArrayList<List<IntRange>>()

    fun add(cellTexts: List<String>) {
        val line = StringBuilder("|")
        val lineRanges = ArrayList<IntRange>()
        for (column in 0 until columns) {
            val text = cellTexts.getOrElse(column) { "" }
            val gap = widths[column] - displayWidth(text)
            val left =
                if (text.isEmpty()) {
                    0
                } else {
                    when (table.alignments.getOrNull(column)) {
                        Alignment.RIGHT -> gap
                        Alignment.CENTER -> gap / 2
                        else -> 0
                    }
                }
            line.append(' ')
            line.append(" ".repeat(left))
            val start = line.length
            line.append(text)
            lineRanges.add(start until line.length)
            line.append(" ".repeat(gap - left)).append(" |")
        }
        lines.add(line.toString())
        ranges.add(lineRanges)
    }

    add(table.header)
    val delimiter = StringBuilder("|")
    for (column in 0 until columns) {
        val width = widths[column]
        delimiter.append(' ')
        delimiter.append(
            when (table.alignments.getOrNull(column)) {
                Alignment.LEFT -> ":" + "-".repeat(width - 1)
                Alignment.RIGHT -> "-".repeat(width - 1) + ":"
                Alignment.CENTER -> ":" + "-".repeat(width - 2) + ":"
                null -> "-".repeat(width)
            },
        )
        delimiter.append(" |")
    }
    lines.add(delimiter.toString())
    ranges.add(emptyList())
    for (row in table.rows) add(row)
    return TableLayout(lines, ranges)
}

/** The lines of [table] as source, without a line prefix. */
internal fun formatTable(table: MarkdownTable): List<String> = layoutLines(table).lines
