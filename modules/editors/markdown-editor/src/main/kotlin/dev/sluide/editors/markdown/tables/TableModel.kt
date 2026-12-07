package dev.sluide.editors.markdown.tables

/** The alignment of a table column; a column without colons in its delimiter cell has none (`null`). */
internal enum class Alignment { LEFT, CENTER, RIGHT }

/**
 * A GFM table as the editing actions see it: every row has exactly `header.size` cells, trimmed, with escaped pipes
 * (`\|`) kept as written. [alignments] has one entry per column.
 */
internal data class MarkdownTable(
    val header: List<String>,
    val alignments: List<Alignment?>,
    val rows: List<List<String>>,
)

/**
 * A table found in a document, as the preview's parser sees it. [start] is the start of the header line, [end] the end
 * of the last row line (without its `\n`). Every line keeps the prefix it was written with (indentation, a quote's
 * `> `, a list marker, a tab): [prefixes] has one per line (header, delimiter row, rows), [prefix] is the delimiter
 * row's, the one a list item's content lines share. [row] and [column] are the cell at the queried offset: row -1 is
 * the header, -2 the delimiter row, the column is clamped to the table.
 */
internal data class TableLocation(
    val start: Int,
    val end: Int,
    val prefix: String,
    val table: MarkdownTable,
    val row: Int,
    val column: Int,
    val prefixes: List<String> = emptyList(),
)
