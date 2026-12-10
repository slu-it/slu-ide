package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.markupediting.DocLine
import dev.sluide.editors.markupediting.splitLines

/**
 * One cell of an AsciiDoc table (ADR 0212, "Tables"): [start] is the offset of its separator or, when it has one, of
 * its cell spec ([spec], e.g. `a`, `^.^`, `2+`); [text] is the cell's source text, trimmed, with `\|` as written and
 * continuation lines as they are, at `[textStart, textEnd)`. An empty cell has [textStart] == [textEnd], where the
 * caret goes: behind its separator and the space after it.
 */
internal class AsciidocCell(
    val start: Int,
    val spec: String,
    val textStart: Int,
    val textEnd: Int,
    val text: String,
)

/**
 * A table of an AsciiDoc source, `|===` to `|===`: [start] is where its block attribute lines (`[%header,cols="3*"]`,
 * `.Title`, [attributes]) begin, [fenceStart] its opening fence line, [closeStart] its closing fence line and [end]
 * the end of that line. The [cells] are in text order, [rows] are the cells in chunks of [columns]. [nested] are the
 * `!===` tables inside its cells (offsets, ends included), which no edit touches. A [readOnly] table has cell spans or
 * duplications, or a shape the editing does not understand: the structural edits leave it alone.
 */
internal class AsciidocTable(
    val start: Int,
    val fenceStart: Int,
    val closeStart: Int,
    val end: Int,
    val attributes: List<String>,
    val columns: Int,
    val header: Boolean,
    val cells: List<AsciidocCell>,
    val nested: List<IntRange>,
    val readOnly: Boolean,
) {
    val rows: List<List<AsciidocCell>> by lazy { cells.chunked(columns) }
}

/** Where a caret is: in [table]'s cell number [cell] (text order), or -1 on a fence or attribute line. */
internal class TablePlace(
    val table: AsciidocTable,
    val cell: Int,
)

private val FENCE = Regex("""\|={3,}""")
private val BLOCK_DELIMITER = Regex("""-{4,}|\.{4,}|\+{4,}|/{4,}""")
private val SPEC =
    Regex("""(?:(?:\d+(?:\.\d*)?|(?:\d*\.)?\d+)[*+])?(?:[<^>](?:\.[<^>])?|(?:[<^>]?\.)?[<^>])?[a-z]?""")
private val SPEC_CHARS = Regex("""[0-9.*+<^>a-z]""")
private val COLS = Regex("""(?<![\w-])cols\s*=\s*(?:"([^"]*)"|'([^']*)'|([^,\]\s"']+))""")
private val OPTION = Regex("""%([A-Za-z]+)|(?<![\w-])(?:options|opts)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^,\]\s"']+))""")
private const val MAX_COLUMNS = 1000

/** Whether [line] belongs to a block's attribute lines: `[...]` (also an anchor) or a `.Title`. */
private fun isAttributeLine(line: String): Boolean {
    val trimmed = line.trimEnd()
    return (trimmed.startsWith("[") && trimmed.endsWith("]")) ||
        (trimmed.length > 1 && trimmed[0] == '.' && !trimmed[1].isWhitespace() && trimmed[1] != '.')
}

/** The attribute line number of [attributes] holding `cols` and its match, null for none. */
internal fun colsMatch(attributes: List<String>): Pair<Int, MatchResult>? {
    for ((index, line) in attributes.withIndex()) {
        val match = COLS.find(line)
        if (match != null) return index to match
    }
    return null
}

/** The value of the `cols` match: the text inside its quotes, if any. */
internal fun MatchResult.colsValue(): String = groups[1]?.value ?: groups[2]?.value ?: groups[3]?.value.orEmpty()

/**
 * The column specs of a `cols` value (`3*` is three, `2*,1` three, `1,2a` two), null when it is no such list or has more
 * than [MAX_COLUMNS] columns.
 */
internal fun expandCols(value: String): List<String>? {
    val entries = ArrayList<String>()
    for (part in value.split(',', ';')) {
        val trimmed = part.trim()
        val repeat = Regex("""(\d+)\*(.*)""").matchEntire(trimmed)
        if (repeat != null) {
            val count = repeat.groupValues[1].toIntOrNull() ?: return null
            if (count + entries.size > MAX_COLUMNS) return null
            repeat(count) { entries += repeat.groupValues[2] }
        } else if (trimmed.isEmpty() || trimmed.all { it.isLetterOrDigit() || it in ".<^>%" }) {
            entries += trimmed
        } else {
            return null
        }
        if (entries.size > MAX_COLUMNS) return null
    }
    return entries.takeIf { it.isNotEmpty() }
}

/** The options of the attribute lines: `%header` and the list of `options="a,b"`. */
internal fun optionsOf(attributes: List<String>): Set<String> =
    attributes
        .filter { it.startsWith("[") }
        .flatMap { line ->
            OPTION.findAll(line).flatMap { match ->
                match.groups[1]?.let { sequenceOf(it.value) }
                    ?: (match.groups[2] ?: match.groups[3] ?: match.groups[4])
                        ?.value
                        ?.split(',')
                        ?.asSequence()
                        ?.map(String::trim)
                        .orEmpty()
            }
        }.toSet()

private class CellBuilder(
    val line: Int,
    val start: Int,
    val spec: String,
    val emptyAt: Int,
) {
    var textStart = -1
    var textEnd = -1

    /** Takes the text in `[from, to)`, whitespace at its ends dropped; blank text changes nothing. */
    fun take(
        text: String,
        from: Int,
        to: Int,
    ) {
        var a = from
        while (a < to && text[a].isWhitespace()) a++
        if (a == to) return
        var b = to
        while (text[b - 1].isWhitespace()) b--
        if (textStart < 0) textStart = a
        textEnd = b
    }

    fun build(text: String): AsciidocCell =
        if (textStart < 0) {
            AsciidocCell(start, spec, emptyAt, emptyAt, "")
        } else {
            AsciidocCell(start, spec, textStart, textEnd, text.substring(textStart, textEnd))
        }
}

/** Where the cell spec before the separator at [pipe] starts, -1 for none: the token must follow white space. */
private fun specStart(
    text: String,
    segmentStart: Int,
    pipe: Int,
    atLineStart: Boolean,
): Int {
    var from = pipe
    while (from > segmentStart && SPEC_CHARS.matches(text[from - 1].toString())) from--
    if (from == pipe || !SPEC.matches(text.substring(from, pipe))) return -1
    val before = if (from > segmentStart) text[from - 1].isWhitespace() else atLineStart
    return if (before) from else -1
}

/** The tables of [text], in order; an unclosed one is none. */
internal fun scanAsciidocTables(text: String): List<AsciidocTable> {
    val lines = splitLines(text)
    val tables = ArrayList<AsciidocTable>()
    val unclosed = HashSet<String>()
    var block: String? = null
    var i = 0
    while (i < lines.size) {
        val line = lines[i].of(text).trimEnd()
        if (block != null) {
            if (line == block) block = null
        } else if (BLOCK_DELIMITER.matches(line)) {
            block = line
        } else if (FENCE.matches(line) && line !in unclosed) {
            val close = (i + 1 until lines.size).firstOrNull { lines[it].of(text).trimEnd() == line }
            if (close == null) {
                unclosed += line
            } else {
                tables += parseTable(text, lines, i, close)
                i = close
            }
        }
        i++
    }
    return tables
}

private fun parseTable(
    text: String,
    lines: List<DocLine>,
    open: Int,
    close: Int,
): AsciidocTable {
    var first = open
    while (first > 0 && isAttributeLine(lines[first - 1].of(text))) first--
    val attributes = (first until open).map { lines[it].of(text).trimEnd() }
    val cells = ArrayList<AsciidocCell>()
    val cellLines = ArrayList<Int>()
    val nested = ArrayList<IntRange>()
    var malformed = false
    var current: CellBuilder? = null
    var nestedStart = -1

    fun finish() {
        current?.let {
            cells += it.build(text)
            cellLines += it.line
        }
    }

    fun continuation(
        from: Int,
        to: Int,
    ) {
        val cell = current
        if (cell != null) {
            cell.take(text, from, to)
        } else if (text.substring(from, to).isNotBlank()) {
            malformed = true
        }
    }
    for (index in open + 1 until close) {
        val line = lines[index]
        val trimmed = line.of(text).trim()
        if (nestedStart >= 0 || trimmed == "!===") {
            if (nestedStart < 0) {
                nestedStart = line.start
            } else if (trimmed == "!===") {
                nested += nestedStart..line.end
                nestedStart = -1
            }
            continuation(line.start, line.end)
            continue
        }
        val pipes = (line.start until line.end).filter { text[it] == '|' && (it == line.start || text[it - 1] != '\\') }
        if (pipes.isEmpty()) {
            continuation(line.start, line.end)
            continue
        }
        var segment = line.start
        for (pipe in pipes) {
            val spec = specStart(text, segment, pipe, segment == line.start)
            continuation(segment, if (spec >= 0) spec else pipe)
            finish()
            val emptyAt = pipe + 1 + if (pipe + 1 < line.end && text[pipe + 1].let { it == ' ' || it == '\t' }) 1 else 0
            current =
                CellBuilder(
                    index,
                    if (spec >=
                        0
                    ) {
                        spec
                    } else {
                        pipe
                    },
                    if (spec >= 0) text.substring(spec, pipe) else "",
                    emptyAt,
                )
            segment = pipe + 1
        }
        current?.take(text, segment, line.end)
    }
    if (nestedStart >= 0) nested += nestedStart..lines[close - 1].end
    finish()

    val expanded = colsMatch(attributes)?.second?.colsValue()?.let(::expandCols)
    val invalidCols = colsMatch(attributes) != null && expanded == null
    val firstLine = (open + 1 until close).firstOrNull { lines[it].of(text).isNotBlank() }
    val firstLineCells = cellLines.count { it == firstLine }
    val columns = expanded?.size ?: maxOf(1, firstLineCells)
    val options = optionsOf(attributes)
    val header =
        "header" in options ||
            (
                "noheader" !in options && close > open + 2 && firstLine == open + 1 && firstLineCells == columns &&
                    lines[open + 2].of(text).isBlank() && open + 2 < close
            )
    return AsciidocTable(
        start = lines[first].start,
        fenceStart = lines[open].start,
        closeStart = lines[close].start,
        end = lines[close].end,
        attributes = attributes,
        columns = columns,
        header = header,
        cells = cells,
        nested = nested,
        readOnly = malformed || invalidCols || cells.any { '+' in it.spec || '*' in it.spec },
    )
}

/** The table [caret] is in (its attribute lines and fences included), null when none or in a nested table. */
internal fun asciidocTableAt(
    text: String,
    caret: Int,
    tables: List<AsciidocTable> = scanAsciidocTables(text),
): TablePlace? {
    val table = tables.firstOrNull { caret in it.start..it.end } ?: return null
    if (table.nested.any { caret in it }) return null
    return TablePlace(table, table.cellAt(caret))
}

/** The number of the cell [caret] is in: the last whose separator it is behind; -1 outside the cells' lines. */
internal fun AsciidocTable.cellAt(caret: Int): Int {
    val inCells = cells.isNotEmpty() && caret >= cells.first().start && caret < closeStart
    return if (inCells) cells.indexOfLast { it.start < caret }.coerceAtLeast(0) else -1
}
