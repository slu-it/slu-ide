package dev.sluide.jsonyaml

/**
 * Where a caret sits in the old text, counted so that it survives a layout change: [significant] non-whitespace
 * characters lie before it (or before the string or comment it is in), and it is [inside] characters into that token.
 */
internal data class CaretAnchor(
    val significant: Int,
    val inside: Int = 0,
)

/**
 * The caret of a format transform, kept on the same character by counting significant (non-whitespace) characters:
 * the layout changes whitespace only, so the number of significant characters before the caret stays. A caret inside a
 * token that is copied verbatim (a string, a comment) keeps its offset in that token instead, see [CaretAnchor].
 */
internal object FormatCaret {
    /** The number of non-whitespace characters in `text[from, to)`. */
    fun nonWhitespace(
        text: CharSequence,
        from: Int,
        to: Int,
    ): Int {
        var count = 0
        for (i in from until to) if (!text[i].isWhitespace()) count++
        return count
    }

    /** The index of the [n]th (0-based) non-whitespace character of [text], or its length when there are fewer. */
    fun offsetOfNth(
        text: CharSequence,
        n: Int,
    ): Int {
        var seen = 0
        for (i in 0 until text.length) {
            if (text[i].isWhitespace()) continue
            if (seen == n) return i
            seen++
        }
        return text.length
    }

    /**
     * The caret in the text after `[start, end)` was replaced by [replacement]. A caret before the range stays, one
     * after it moves by the length difference, one inside goes to the character that has the [anchor]'s significant
     * characters before it, plus its offset inside the token (a caret in whitespace so lands on the next token, at the
     * end when none follows). The caller clamps [caret] to the old text.
     */
    fun after(
        start: Int,
        end: Int,
        replacement: CharSequence,
        caret: Int,
        anchor: (caret: Int) -> CaretAnchor,
    ): Int =
        when {
            caret < start -> {
                caret
            }

            caret > end -> {
                caret + replacement.length - (end - start)
            }

            else -> {
                val at = anchor(caret)
                start + offsetOfNth(replacement, at.significant) + at.inside
            }
        }
}
