package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.TokenStyle

/**
 * The inline syntax of AsciiDoc text, fed line by line: marks (`*bold*`, `_italic_`, `` `mono` ``, `+pass+`,
 * `#mark#`), attribute references, anchors, cross references, macros and bare URLs. Spans go to [spans] in text
 * order; the marks of a paragraph pair across its lines until [flush] at a blank line or a block.
 *
 * Constrained marks (one character) follow Asciidoctor's rules (`asciidoctor.rb`, the constrained quote patterns). A
 * mark opens before a non-blank and after a character that is none of the word characters (letters, digits, `_`) or
 * the ones listed here, which is the character before its `[role]` prefix when it has one; it closes after a non-blank
 * and before a character that is none of the ones listed here:
 * - `*bold*` and `_italic_`: no `;`, `:` or `}` before the opening mark, no word character after the closing one;
 * - `` `mono` ``: no `;`, `:`, `}`, `"`, `'` or `` ` `` before the opening mark, no word character, `"`, `'` or `` ` ``
 *   after the closing one;
 * - `#mark#`: no `&`, `;`, `:` or `}` before the opening mark, no word character after the closing one.
 *
 * Doubled marks may sit inside words. A single opening mark closed by a doubled run (`*C**`, `[.line-through]#C##`)
 * closes with the last character of the run, the first being text, unless a doubled mark is open or a word character
 * follows. The first unclosed opener of a kind pairs with the first closer after it. A mark inside another keeps its own spans and the
 * outer one fills the rest, except monospace and passthrough, which hold their content literally.
 *
 * Linear: every search for a closing bracket remembers where it found one (or that there is none) instead of
 * searching again from each opener.
 *
 * [onPair] hears of every pair of marks that closes: the position of the opening mark, the end after the closing one
 * and the length of the mark, so that the word count can drop exactly the marks that pair.
 */
internal class AsciidocInlines(
    private val text: String,
    private val spans: MutableList<HighlightSpan>,
    private val onPair: (start: Int, end: Int, length: Int) -> Unit = { _, _, _ -> },
) {
    private enum class Mark(
        val char: Char,
        val length: Int,
        val style: TokenStyle?,
        val literal: Boolean = false,
    ) {
        BOLD('*', 1, TokenStyle.KEYWORD),
        BOLD2('*', 2, TokenStyle.KEYWORD),
        ITALIC('_', 1, TokenStyle.TYPE),
        ITALIC2('_', 2, TokenStyle.TYPE),
        MONO('`', 1, TokenStyle.STRING, literal = true),
        MONO2('`', 2, TokenStyle.STRING, literal = true),
        MARK('#', 1, null),
        MARK2('#', 2, null),
        PASS('+', 1, TokenStyle.STRING, literal = true),
        PASS2('+', 2, TokenStyle.STRING, literal = true),
        PASS3('+', 3, TokenStyle.STRING, literal = true),
    }

    /** An opening mark at [position], with the start of the `[.role]` before it or -1. */
    private class Open(
        val position: Int,
        val prefix: Int,
    )

    /** The first position of [needle] at or after a position, found once for all searches that follow in the text. */
    private inner class Finder(
        val needle: String,
    ) {
        private var found = -1
        private var noneFrom = Int.MAX_VALUE

        fun next(from: Int): Int {
            if (from >= noneFrom) return -1
            if (found >= from) return found
            val at = text.indexOf(needle, from)
            if (at < 0) {
                noneFrom = from
            } else {
                found = at
            }
            return at
        }
    }

    private val open = arrayOfNulls<Open>(Mark.entries.size)
    private val closeBracket = Finder("]")
    private val closeAnchor = Finder("]]")
    private val closeReference = Finder(">>")
    private var prefixStart = -1
    private var prefixEnd = -1

    /** A macro whose target would run to here has no bracket after it. */
    private var noBracketBefore = -1

    /** Forgets the open marks: a blank line or a block ends the paragraph. */
    fun flush() {
        open.fill(null)
        prefixEnd = -1
    }

    /** Scans the text from [start] to [end], which is within a line. */
    fun feed(
        start: Int,
        end: Int,
    ) {
        var i = start
        while (i < end) {
            val c = text[i]
            i =
                when {
                    c == '\\' -> escape(i, end)
                    c == '*' || c == '_' || c == '`' || c == '#' || c == '+' -> mark(c, i, start, end)
                    c == '{' -> reference(i, end)
                    c == '<' -> crossReference(i, end)
                    c == '[' -> bracket(i, end)
                    c in 'a'..'z' -> word(i, start, end)
                    else -> i + 1
                }
        }
    }

    private fun add(
        start: Int,
        end: Int,
        style: TokenStyle,
    ) {
        spans += HighlightSpan(start, end, style)
    }

    /**
     * A backslash before a mark or bracket takes away its meaning: the whole run of it is text. So does one before a
     * word, which cannot start a macro or URL then.
     */
    private fun escape(
        i: Int,
        end: Int,
    ): Int {
        if (i + 1 >= end) return i + 1
        val c = text[i + 1]
        var at = i + 1
        if (c in 'a'..'z') {
            while (at < end && text[at] in 'a'..'z') at++
        } else if (c in ESCAPABLE) {
            while (at < end && text[at] == c) at++
        }
        return at
    }

    private fun mark(
        c: Char,
        i: Int,
        start: Int,
        end: Int,
    ): Int {
        var length = 1
        while (i + length < end && text[i + length] == c) length++
        val mark = Mark.entries.firstOrNull { it.char == c && it.length == length } ?: return i + length
        val after = if (i + length >= end) ' ' else text[i + length]
        if (open[mark.ordinal] == null && closesWithLastOfRun(c, i, after)) return i + 2
        val opening = if (prefixEnd == i) prefixStart else i
        val before = if (opening == start) ' ' else text[opening - 1]
        val before1 = if (i == start) ' ' else text[i - 1]
        val constrained = mark.length == 1
        val canOpen = !after.isWhitespace() && (!constrained || !(isWord(before) || before in noOpenAfter(c)))
        val canClose = !before1.isWhitespace() && (!constrained || !(isWord(after) || after in noCloseBefore(c)))
        val opener = open[mark.ordinal]
        if (opener != null && canClose) {
            close(mark, opener, i + length)
        } else if (opener == null && canOpen) {
            open[mark.ordinal] = Open(i, if (prefixEnd == i) prefixStart else -1)
        }
        return i + length
    }

    /** The characters after which a constrained mark of [c] cannot open, besides word characters. */
    private fun noOpenAfter(c: Char) =
        when (c) {
            '`' -> NO_OPEN_AFTER_MONO
            '#' -> NO_OPEN_AFTER_MARK
            else -> NO_OPEN_AFTER
        }

    /** The characters before which a constrained mark of [c] cannot close, besides word characters. */
    private fun noCloseBefore(c: Char) = if (c == '`') QUOTES else ""

    /**
     * Whether the run of [c] at [i], met while no mark of its own length is open, closes the single mark of [c] that
     * is open, with its last character: a doubled run (`*C**`) has its first as text, and [after] the run does not
     * forbid a close. A run of one is the single mark itself, which is then not open here, so it is no close.
     */
    private fun closesWithLastOfRun(
        c: Char,
        i: Int,
        after: Char,
    ): Boolean {
        val single = Mark.entries.first { it.char == c } // the single mark is the first of each character
        val opener = open[single.ordinal] ?: return false
        if (isWord(after) || after in noCloseBefore(c)) return false
        close(single, opener, i + 2)
        return true
    }

    /**
     * Closes [mark] opened by [opener] at [end]: its role prefix becomes an annotation and it gets the spans of the
     * marks inside it, which its own style only fills around. Marks opened inside it and still open are dropped.
     */
    private fun close(
        mark: Mark,
        opener: Open,
        end: Int,
    ) {
        onPair(opener.position, end, mark.length)
        open[mark.ordinal] = null
        for (k in open.indices) {
            if ((open[k]?.position ?: -1) > opener.position) open[k] = null
        }
        var first = spans.size
        while (first > 0 && spans[first - 1].start >= opener.position) first--
        val inner = ArrayList(spans.subList(first, spans.size))
        spans.subList(first, spans.size).clear()
        if (opener.prefix >= 0) add(opener.prefix, opener.position, TokenStyle.ANNOTATION)
        val style = mark.style
        when {
            style == null -> {
                spans += inner
            }

            mark.literal -> {
                add(opener.position, end, style)
            }

            else -> {
                var at = opener.position
                for (span in inner) {
                    if (span.start > at) add(at, span.start, style)
                    spans += span
                    at = span.end
                }
                if (end > at) add(at, end, style)
            }
        }
    }

    /** `{name}`. */
    private fun reference(
        i: Int,
        end: Int,
    ): Int {
        var at = i + 1
        if (at < end && isAttributeNameChar(text[at], first = true)) {
            while (at < end && isAttributeNameChar(text[at], first = false)) at++
            if (at < end && text[at] == '}') {
                add(i, at + 1, TokenStyle.PROPERTY)
                return at + 1
            }
        }
        return i + 1
    }

    /** `<<id>>` or `<<id,text>>`. */
    private fun crossReference(
        i: Int,
        end: Int,
    ): Int {
        var length = 1
        while (i + length < end && text[i + length] == '<') length++
        if (length == 2 && i + 2 < end && !text[i + 2].isWhitespace() && text[i + 2] != '>') {
            val close = closeReference.next(i + 2)
            if (close >= 0 && close + 2 <= end) {
                add(i, close + 2, TokenStyle.ATTRIBUTE)
                return close + 2
            }
        }
        return i + length
    }

    /** An anchor `[[id]]`, or the `[.role]` or `[#id]` before a mark, which the mark's closing makes an annotation. */
    private fun bracket(
        i: Int,
        end: Int,
    ): Int {
        if (i + 1 >= end) return i + 1
        if (text[i + 1] == '[') {
            val close = closeAnchor.next(i + 2)
            if (close > i + 2 && close + 2 <= end) {
                add(i, close + 2, TokenStyle.ANNOTATION)
                return close + 2
            }
            return i + 2
        }
        if (text[i + 1] == '.' || text[i + 1] == '#') {
            val close = closeBracket.next(i + 2)
            if (close in 0 until end - 1 && text[close + 1] in MARK_CHARS) {
                prefixStart = i
                prefixEnd = close + 1
                return close + 1
            }
        }
        return i + 1
    }

    /** A macro name or URL scheme at the start of a word at [i]; the end of the word otherwise. */
    private fun word(
        i: Int,
        start: Int,
        end: Int,
    ): Int {
        if (i > start && isWord(text[i - 1])) return i + 1
        var at = i
        while (at < end && text[at] in 'a'..'z') at++
        if (at >= end || text[at] != ':') return at
        val name = text.substring(i, at)
        return when {
            name in SCHEMES && text.startsWith("//", at + 1) -> url(i, at + 3, end)
            name in MACROS -> macro(i, at, end)
            else -> at
        }
    }

    /** `name:target[` or `name::target[` with a closing bracket on the line: name and target are an attribute. */
    private fun macro(
        i: Int,
        colon: Int,
        end: Int,
    ): Int {
        var at = colon + 1
        if (at < end && text[at] == ':') at++
        if (at < noBracketBefore) return colon
        while (at < end && !text[at].isWhitespace() && text[at] != '[') at++
        if (at >= end || text[at] != '[') {
            noBracketBefore = at
            return colon
        }
        val close = closeBracket.next(at + 1)
        if (close < 0 || close >= end) {
            noBracketBefore = at
            return colon
        }
        add(i, at, TokenStyle.ATTRIBUTE)
        return at
    }

    /** A URL from [i] with its text from [from] on, up to a blank, bracket or quote, without trailing punctuation. */
    private fun url(
        i: Int,
        from: Int,
        end: Int,
    ): Int {
        var at = from
        var parenthesis = false
        while (at < end && !text[at].isWhitespace() && text[at] !in URL_STOPS) {
            if (text[at] == '(') parenthesis = true
            at++
        }
        val stop = at
        while (at > from && (text[at - 1] in URL_TRAILING || (text[at - 1] == ')' && !parenthesis))) at--
        if (at == from) return stop
        add(i, at, TokenStyle.ATTRIBUTE)
        return at
    }

    private fun isWord(c: Char) = c.isLetterOrDigit() || c == '_'

    private companion object {
        const val ESCAPABLE = "*_`#+{<["
        const val MARK_CHARS = "*_`#+"

        /** A constrained mark does not open right after these, as Asciidoctor's. */
        const val NO_OPEN_AFTER = ":;}"
        const val NO_OPEN_AFTER_MONO = ":;}\"'`"
        const val NO_OPEN_AFTER_MARK = "&:;}"
        const val QUOTES = "\"'`"
        const val URL_STOPS = "[<>\""
        const val URL_TRAILING = ".,;:!?'"
        val SCHEMES = setOf("http", "https", "ftp", "irc")
        val MACROS =
            setOf(
                "xref",
                "link",
                "mailto",
                "image",
                "include",
                "kbd",
                "btn",
                "menu",
                "footnote",
                "pass",
                "ifdef",
                "ifndef",
                "ifeval",
                "endif",
            )
    }
}

/** Whether [c] may be in the name of a document attribute; the first character may not be a hyphen. */
internal fun isAttributeNameChar(
    c: Char,
    first: Boolean,
) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || (!first && c == '-')
