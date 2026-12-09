package dev.sluide.editors.markdown.editing

/**
 * A line split into the parts the Markdown block actions look at: [indent], the block [quote] markers (`> `, `> > `),
 * the whitespace [inner] after them, a list marker ([listMarker] `-`, `*`, `+`, `12.`, `3)`) with its [gap], and a
 * task checkbox ([task] `[ ]`, `[x]`, `[X]`) with its [taskGap]. A numbered marker has its [number] (with [digits]
 * digits) and [delimiter] `.` or `)`. Without a quote all leading whitespace is [indent].
 */
internal class ParsedLine(
    val indent: String,
    val quote: String,
    val inner: String,
    val listMarker: String?,
    val number: Int?,
    val delimiter: Char?,
    val digits: Int,
    val gap: String,
    val task: String?,
    val taskGap: String,
) {
    /** Where the list marker, or without one the content, starts. */
    val markerStart: Int get() = indent.length + quote.length + inner.length

    /** Where the item's text (after marker and checkbox), or the line's text without a marker, starts. */
    val contentStart: Int
        get() = markerStart + markerWidth + gap.length + (task?.length ?: 0) + taskGap.length

    /** The length of the list marker, 0 without one. */
    val markerWidth: Int get() = listMarker?.length ?: 0

    val isItem: Boolean get() = listMarker != null
    val isBullet: Boolean get() = listMarker != null && number == null

    /** The whitespace run that nests the line: the indent, or after a quote the whitespace behind it. */
    val levelWhitespace: String get() = if (quote.isEmpty()) indent else inner

    /** Where [levelWhitespace] starts in the line. */
    val levelStart: Int get() = if (quote.isEmpty()) 0 else indent.length + quote.length

    val isChecked: Boolean get() = task != null && task != "[ ]"
}

private val PREFIX = Regex("""^([ \t]*)((?:>[ \t]?)*)([ \t]*)""")
private val ITEM =
    Regex("""^(?:(?:[-*+]|(\d{1,9})([.)]))(?=[ \t]|$)([ \t]*)(?:(\[[ xX]])(?=[ \t]|$)([ \t]*))?)?""")
private val RULE = Regex("""^([-*_])([ \t]*\1){2,}[ \t]*$""")

/** The match of a regex that can match the empty string, so it matches at the start of every input. */
private fun Regex.matchAtStart(input: String): MatchResult =
    requireNotNull(matchAt(input, 0)) { "$this matches every input" }

/** Splits [line] (without its `\n`); a thematic break (`---`, `* * *`) is no list item. */
internal fun parseLine(line: String): ParsedLine {
    val prefix = PREFIX.matchAtStart(line)
    val rest = line.substring(prefix.value.length)
    val item = ITEM.matchAtStart(if (RULE.matches(rest)) "" else rest)
    val marker =
        item.value.length - item.groupValues[3].length - item.groupValues[4].length - item.groupValues[5].length
    return ParsedLine(
        indent = prefix.groupValues[1],
        quote = prefix.groupValues[2],
        inner = prefix.groupValues[3],
        listMarker = item.value.substring(0, marker).takeIf { it.isNotEmpty() },
        number = item.groupValues[1].toIntOrNull(),
        delimiter = item.groupValues[2].firstOrNull(),
        digits = item.groupValues[1].length,
        gap = item.groupValues[3],
        task = item.groupValues[4].takeIf { it.isNotEmpty() },
        taskGap = item.groupValues[5],
    )
}

private val FENCE = Regex("^(`{3,}|~{3,})(.*)\$")

/**
 * The lines of fenced code blocks: [inside] are the lines after an opening fence up to and including the closing one,
 * [opener] the opening fence lines. Inside lines are no structure (their text is code); an opening fence is a line of
 * text at its own width, which cannot be a lazy continuation.
 */
internal class Fences(
    val inside: BooleanArray,
    val opener: BooleanArray,
) {
    fun contains(index: Int): Boolean = inside[index] || opener[index]
}

/**
 * A simple scan by line from the document start: a line that is, behind its indent, quote and list markers, only a run
 * of at least three backticks or tildes opens a fence (a backtick fence's info string has no backtick); a run of the
 * same character at least as long and nothing else closes it.
 */
internal fun fencedLines(strs: List<String>): Fences {
    val inside = BooleanArray(strs.size)
    val opener = BooleanArray(strs.size)
    var open: String? = null
    for ((i, line) in strs.withIndex()) {
        val current = open
        if (current != null) inside[i] = true
        val match = FENCE.matchEntire(line.substring(parseLine(line).contentStart)) ?: continue
        val run = match.groupValues[1]
        val info = match.groupValues[2]
        if (current == null) {
            if (run[0] == '~' || '`' !in info) {
                open = run
                opener[i] = true
            }
        } else if (run[0] == current[0] && run.length >= current.length && info.isBlank()) {
            open = null
        }
    }
    return Fences(inside, opener)
}
