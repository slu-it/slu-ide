package dev.sluide.jsonyaml

/** One indentation unit of a reformat: one tab, or [size] spaces. */
data class FormatIndent(
    val useTabs: Boolean,
    val size: Int,
)

/** The editor selection `[start, end)` a transform is asked to work on; the transform widens it to a whole value. */
data class FormatScope(
    val start: Int,
    val end: Int,
)

/** What a format transform answers. All offsets are UTF-16 offsets into the text it was given. */
sealed interface FormatOutcome {
    /** Replace `[start, end)` of the input with [text]; [caret] is the offset in the text after the replacement. */
    data class Changed(
        val start: Int,
        val end: Int,
        val text: String,
        val caret: Int,
    ) : FormatOutcome

    /** The text is already in the wanted form. */
    data object Unchanged : FormatOutcome

    /** Nothing was changed, for the reason in [message] (shown to the user). */
    data class Refused(
        val message: String,
    ) : FormatOutcome
}

/** The selection as a non-empty range inside a text of [length] characters, or null (no selection: the whole text). */
internal fun FormatScope?.effective(length: Int): FormatScope? {
    if (this == null) return null
    val from = start.coerceIn(0, length)
    val to = end.coerceIn(0, length)
    return if (to > from) FormatScope(from, to) else null
}

/** Whether [text] holds nothing but whitespace (after a byte order mark): there is nothing to format. */
internal fun isBlankText(text: String): Boolean {
    for (i in JsonLines.bomLength(text) until text.length) if (!text[i].isWhitespace()) return false
    return true
}
