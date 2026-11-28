package dev.sluide.jsonyaml

/**
 * Writes the tokens of `text[from, to)` on one line: comments and trailing commas dropped, no whitespace between
 * tokens, or with [spaced] one space after `:` and `,` (the JSON Lines layout). Strings and numbers are copied.
 */
internal class JsonCompact(
    private val text: String,
    private val out: FormatBuilder,
    private val spaced: Boolean,
    private val cancelled: () -> Boolean,
) {
    /** Writes the range into the builder; false when [cancelled] said so. */
    fun write(
        from: Int,
        to: Int,
    ): Boolean {
        val reader = JsonTokenReader(text, from, to, JsonTokenReader.Mode.MINIFIED)
        var count = 0
        while (reader.next()) {
            if (++count % CANCEL_INTERVAL == 0 && cancelled()) return false
            when (reader.kind) {
                JsonTokenKind.COLON -> out.append(if (spaced) ": " else ":")
                JsonTokenKind.COMMA -> out.append(if (spaced) ", " else ",")
                else -> out.append(text, reader.start, reader.end)
            }
        }
        return true
    }

    private companion object {
        const val CANCEL_INTERVAL = 1024
    }
}
