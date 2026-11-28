package dev.sluide.jsonyaml

/** Reformat and Minify for JSON, JSONC and JSON Lines, working on the scanner's tokens so that comments stay. */
object JsonFormat {
    /**
     * Writes the JSON in [text] with one member or element per line, indented by [indent]; JSON Lines get each line
     * compact (`{"a": 1}`). [scope] (the selection) is widened to the smallest value covering it; none means the whole
     * document. [caret] stays on the same character. Null once [cancelled] says true.
     */
    fun reformat(
        text: String,
        dialect: JsonDialect,
        indent: FormatIndent,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean = { false },
    ): FormatOutcome? = JsonFormatEngine().reformat(text, dialect, indent, scope, caret, cancelled)

    /** Writes the JSON in [text] without whitespace, comments and trailing commas; [scope] and [caret] as in [reformat]. */
    fun minify(
        text: String,
        dialect: JsonDialect,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean = { false },
    ): FormatOutcome? = JsonFormatEngine().minify(text, dialect, scope, caret, cancelled)
}
