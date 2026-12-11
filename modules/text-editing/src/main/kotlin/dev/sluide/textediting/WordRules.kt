package dev.sluide.textediting

/**
 * What a word is, for the word counts of plain text and of every markup format (ADR 0206, 0211, 0213). FX-free.
 *
 * A word is a run of letters, digits and combining marks. Inside a run between two letters or digits, an apostrophe
 * (`'`, `’`) or a hyphen (`-`, U+2010, U+2011) continues the word (`don't`, `well-known`), and between two digits so
 * do `.` and `,` (`1,234.56`); an underscore ends it. Every Han ideograph is a word of its own and ends a run; kana and
 * Hangul count like other letters (their words are separated by spaces or not at all). A format feeds the text that
 * counts, with a space where something ends a word.
 */
object WordRules {
    /** The words of [text]. */
    fun count(text: CharSequence): Int {
        var count = 0
        var inWord = false
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            val next = i + Character.charCount(cp)
            when {
                isIdeograph(cp) -> {
                    count++
                    inWord = false
                }

                isWordPart(cp) -> {
                    if (!inWord) count++
                    inWord = true
                }

                inWord && continuesWord(text, i, cp, next) -> {}

                else -> {
                    inWord = false
                }
            }
            i = next
        }
        return count
    }

    /** Whether [cp] at [at], inside a word, joins the letters or digits around it. */
    private fun continuesWord(
        text: CharSequence,
        at: Int,
        cp: Int,
        next: Int,
    ): Boolean {
        // Nothing follows: the run ends here either way.
        if (next >= text.length) return false
        val after = Character.codePointAt(text, next)
        // An ideograph after it needs no test: the next turn counts it and ends the run, whatever this returns.
        if (!isWordPart(after)) return false
        val before = Character.codePointBefore(text, at)
        return when (cp) {
            '\''.code, '’'.code, '-'.code, 0x2010, 0x2011 -> {
                true
            }

            '.'.code, ','.code -> {
                Character.isDigit(before) && Character.isDigit(after)
            }

            else -> {
                false
            }
        }
    }

    private fun isIdeograph(cp: Int) = Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

    private fun isWordPart(cp: Int): Boolean =
        Character.isLetterOrDigit(cp) ||
            when (Character.getType(cp).toByte()) {
                Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
                else -> false
            }
}
