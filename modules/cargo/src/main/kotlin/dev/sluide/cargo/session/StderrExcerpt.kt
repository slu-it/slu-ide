package dev.sluide.cargo.session

private const val MAX_LINES = 20
private const val MAX_CHARS = 2_000

// A CSI sequence (colour): ESC [ parameter bytes 0-? , intermediates, final byte; or an OSC sequence (a hyperlink):
// ESC ] text, ended by BEL or ESC \. cargo is asked not to colour or link, a project's `[term]` may still do.
private val ESCAPES = Regex("\u001B\\[[0-?]*[ -/]*[@-~]|\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)")

/** The embedding, override and isolate controls that can reorder the text around them. */
private fun isBidiControl(c: Char) = c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069'

/** What the Cargo view shows of a failed cargo's stderr. */
internal object StderrExcerpt {
    /**
     * The last 20 lines of [stderr], at most 2,000 characters (the last ones, never half of a surrogate pair), without
     * escape sequences, control characters (newlines and tabs stay) and bidirectional controls.
     */
    fun of(stderr: String): String {
        val kept =
            ESCAPES
                .replace(stderr, "")
                .filter { (!it.isISOControl() || it == '\n' || it == '\t') && !isBidiControl(it) }
                .trim()
                .lines()
                .takeLast(MAX_LINES)
                .joinToString("\n")
                .takeLast(MAX_CHARS)
        return kept
            .removePrefix(
                kept
                    .firstOrNull()
                    ?.takeIf { it.isLowSurrogate() }
                    ?.toString()
                    .orEmpty(),
            ).trim()
    }
}
