package dev.sluide.testruns.ui

/** A replacement in a text of lines: from a line and column to another, by [text]. */
internal data class LinesEdit(
    val fromLine: Int,
    val fromColumn: Int,
    val toLine: Int,
    val toColumn: Int,
    val text: String,
)

/**
 * The edit that inserts [lines] (at least one) before line [index] of a text of [count] lines, `0` for an empty text;
 * [lengthOf] gives a line's length.
 */
internal fun lineInsertion(
    count: Int,
    index: Int,
    lines: List<String>,
    lengthOf: (Int) -> Int,
): LinesEdit {
    val text = lines.joinToString("\n")
    return when {
        count == 0 -> LinesEdit(0, 0, 0, 0, text)
        index == count -> (count - 1).let { last -> LinesEdit(last, lengthOf(last), last, lengthOf(last), "\n$text") }
        else -> LinesEdit(index, 0, index, 0, "$text\n")
    }
}

/** The edit that removes the lines [from] (inclusive) until [to] (exclusive) of a text of [count] lines. */
internal fun lineRemoval(
    count: Int,
    from: Int,
    to: Int,
    lengthOf: (Int) -> Int,
): LinesEdit {
    val last = count - 1
    return when {
        to < count -> LinesEdit(from, 0, to, 0, "")
        from == 0 -> LinesEdit(0, 0, last, lengthOf(last), "")
        else -> LinesEdit(from - 1, lengthOf(from - 1), last, lengthOf(last), "")
    }
}
