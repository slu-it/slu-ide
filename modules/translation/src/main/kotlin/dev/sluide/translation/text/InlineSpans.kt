package dev.sluide.translation.text

import java.util.regex.Pattern

/**
 * The spans of one stretch (a line, a table cell, or a paragraph wrapped over lines) that must not reach the translation
 * model: bare URLs and e-mail addresses (all modes) and, in Markdown, inline code, autolinks, inline HTML tags and
 * comments, footnote references and the `[`/`![` and `](target)`/`][ref]` parts of links and images (the link text
 * stays out of the spans). In AsciiDoc: monospace and `+passthrough+` spans, attribute references `{name}`, anchors
 * `[[id]]`, cross references `<<id>>`, attribute lists before a mark (`[.role]#text#`), and inline macros
 * (`image:`, `kbd:`, `indexterm:`, and any other `name:target[...]` whole; of `xref:`, `link:`, `mailto:`,
 * `footnote:[]`, `<<id,text>>` and `url[text]` only the markup around the text). Backslash escapes are skipped,
 * so an escaped bracket starts nothing.
 *
 * Linear in the stretch: bracket partners and code-span closers are found in one pass, every other search is bounded
 * by a small limit or by a cached position. Spans never cross the end of the stretch.
 */
internal object InlineSpans {
    /** The spans in [start] to [end] (exclusive) of [text] as sorted, disjoint inclusive ranges. */
    fun find(
        text: String,
        start: Int,
        end: Int,
        markup: Markup,
    ): List<IntRange> = Scanner(text, start, end, markup).spans()

    private const val MAX_TARGET = 2000
    private const val MAX_LABEL = 500
    private const val NOT_SEARCHED = -2
    private const val NO_MACRO = -1
    private const val MAX_PASSTHROUGH = 3
    private const val MAX_NAME = 64
    private const val MARKS = "#*_`^~"
    private val URL_SCHEMES = setOf("http", "https", "ftp", "irc", "file")
    private val CUSTOM_NAME: Pattern = Pattern.compile("[a-z][a-z0-9_-]*")
    private val TEXT_MACROS = setOf("xref", "link", "mailto", "footnote")
    private val WHOLE_MACROS =
        setOf(
            "image",
            "kbd",
            "btn",
            "menu",
            "anchor",
            "pass",
            "stem",
            "latexmath",
            "asciimath",
            "indexterm",
            "indexterm2",
            "icon",
            "audio",
            "video",
            "footnoteref",
        )

    private class Scanner(
        private val text: String,
        private val start: Int,
        private val end: Int,
        markup: Markup,
    ) {
        private val markdown = markup == Markup.MARKDOWN
        private val ascii = markup == Markup.ASCIIDOC
        private val spans = ArrayList<IntRange>()
        private var spanEnd = start
        private var closers: HashMap<Int, Int>? = null
        private var partners: IntArray? = null
        private var tickClosers: HashMap<Int, Int>? = null
        private var plusClosers: HashMap<Int, Int>? = null
        private var commentClose = NOT_SEARCHED
        private var escapedOpen = false

        fun spans(): List<IntRange> {
            var i = start
            while (i < end) {
                val c = text[i]
                i =
                    when {
                        ascii -> asciiAt(i, c)
                        markdown && c == '\\' -> escape(i)
                        markdown && c == '`' -> codeSpan(i)
                        markdown && c == '!' && i + 1 < end && text[i + 1] == '[' -> link(i, i + 1)
                        markdown && c == '[' -> link(i, i)
                        markdown && c == ']' -> closer(i)
                        markdown && c == '<' -> angle(i)
                        c == 'h' || c == 'H' || c == 'w' || c == 'W' -> url(i)
                        c == '@' -> email(i)
                        else -> i + 1
                    }
            }
            return spans
        }

        /** A backslash escape stays text; an escaped `[` also switches off the standalone `](target)` search. */
        private fun escape(i: Int): Int {
            if (i + 1 < end && text[i + 1] == '[') escapedOpen = true
            return i + 2
        }

        private fun add(
            from: Int,
            to: Int,
        ) {
            spans += from until to
            spanEnd = to
        }

        private fun codeSpan(i: Int): Int {
            var run = i
            while (run < end && text[run] == '`') run++
            val closing = tickClosers()[i] ?: return run
            val closeEnd = closing + (run - i)
            add(i, closeEnd)
            return closeEnd
        }

        /** Start of each backtick run to the start of the next run of the same length. */
        private fun tickClosers(): HashMap<Int, Int> {
            tickClosers?.let { return it }
            val starts = ArrayList<Int>()
            val lengths = ArrayList<Int>()
            var i = start
            while (i < end) {
                if (text[i] != '`') {
                    i++
                    continue
                }
                var run = i
                while (run < end && text[run] == '`') run++
                // A backslash escapes the first backtick; the scanner starts a run after it.
                val escaped = if (i > start && text[i - 1] == '\\') 1 else 0
                if (run - i > escaped) {
                    starts += i + escaped
                    lengths += run - i - escaped
                }
                i = run
            }
            val closers = HashMap<Int, Int>()
            val latest = HashMap<Int, Int>()
            for (k in starts.indices.reversed()) {
                latest[lengths[k]]?.let { closers[starts[k]] = it }
                latest[lengths[k]] = starts[k]
            }
            tickClosers = closers
            return closers
        }

        private fun partner(open: Int): Int {
            val known = partners ?: computePartners().also { partners = it }
            return known[open - start]
        }

        private fun computePartners(): IntArray {
            val result = IntArray(end - start) { -1 }
            val stack = ArrayList<Int>()
            var i = start
            while (i < end) {
                when (text[i]) {
                    '\\' -> i++
                    '[' -> stack += i
                    ']' -> if (stack.isNotEmpty()) result[stack.removeLast() - start] = i
                }
                i++
            }
            return result
        }

        /** A link or image whose `[` is at [open] (the span starts at [from], one before for an image). */
        private fun link(
            from: Int,
            open: Int,
        ): Int {
            val close = partner(open)
            if (close < 0) return from + 1
            if (from == open && open + 1 < close && text[open + 1] == '^' &&
                (open + 2 until close).none { text[it].isWhitespace() }
            ) {
                add(open, close + 1)
                return close + 1
            }
            val after = close + 1
            val targetEnd =
                when {
                    after >= end -> -1
                    text[after] == '(' -> target(after)
                    text[after] == '[' -> label(after)
                    else -> -1
                }
            if (targetEnd < 0) return from + 1
            add(from, open + 1)
            (closers ?: HashMap<Int, Int>().also { closers = it })[close] = targetEnd
            return open + 1
        }

        /** The `](target)` or `][ref]` part at a `]`; also standalone, for a link text that began on an earlier line (a stretch of one line). */
        private fun closer(i: Int): Int {
            closers?.remove(i)?.let {
                add(i, it)
                return it
            }
            if (escapedOpen) return i + 1
            val next = if (i + 1 < end) text[i + 1] else ' '
            val targetEnd =
                when (next) {
                    '(' -> target(i + 1)
                    '[' -> label(i + 1)
                    else -> -1
                }
            if (targetEnd < 0) return i + 1
            add(i, targetEnd)
            return targetEnd
        }

        /** The exclusive end of the parenthesized target at [open], balanced, with quoted titles; -1 if unclosed. */
        private fun target(open: Int): Int {
            val limit = minOf(end, open + MAX_TARGET)
            var depth = 1
            var quote = '\u0000'
            var j = open + 1
            while (j < limit) {
                val c = text[j]
                when {
                    c == '\\' -> j++
                    quote != '\u0000' -> if (c == quote) quote = '\u0000'
                    (c == '"' || c == '\'') && text[j - 1].isWhitespace() -> quote = c
                    c == '(' -> depth++
                    c == ')' -> if (--depth == 0) return j + 1
                }
                j++
            }
            return -1
        }

        private fun label(open: Int): Int {
            val limit = minOf(end, open + MAX_LABEL)
            for (j in open + 1 until limit) {
                if (text[j] == ']') return j + 1
                if (text[j] == '[') return -1
            }
            return -1
        }

        private fun angle(i: Int): Int {
            if (text.startsWith("<!--", i)) {
                if (commentClose == NOT_SEARCHED || (commentClose >= 0 && commentClose < i + 4)) {
                    commentClose = indexIn("-->", i + 4)
                }
                if (commentClose < 0) return i + 1
                add(i, commentClose + 3)
                return commentClose + 3
            }
            val tagEnd = HtmlTags.tagEnd(text, i, end)
            if (tagEnd < 0) return i + 1
            add(i, tagEnd)
            return tagEnd
        }

        private fun indexIn(
            marker: String,
            from: Int,
        ): Int {
            for (i in from..end - marker.length) if (text.startsWith(marker, i)) return i
            return -1
        }

        private fun url(i: Int): Int {
            if (i > start && text[i - 1].isLetterOrDigit()) return i + 1
            val scheme =
                when {
                    text.regionMatches(i, "https://", 0, 8, ignoreCase = true) -> 8
                    text.regionMatches(i, "http://", 0, 7, ignoreCase = true) -> 7
                    text.regionMatches(i, "www.", 0, 4, ignoreCase = true) -> 4
                    else -> return i + 1
                }
            // "www." needs an alphanumeric after it; checked before the scan so "www.!www.!" stays linear.
            if (scheme == 4 && (i + 4 >= end || !text[i + 4].isLetterOrDigit())) return i + 1
            var j = i + scheme
            var opens = 0
            var closes = 0
            while (j < end) {
                val c = text[j]
                if (c.isWhitespace() || c == '<' || c == '>' || c == '"' || (markdown && c == ']') ||
                    (ascii && (c == '[' || c == ']'))
                ) {
                    break
                }
                if (c == '(') {
                    opens++
                } else if (c == ')') {
                    closes++
                }
                j++
            }
            while (j > i + scheme) {
                val c = text[j - 1]
                when {
                    c in ".,;:!?'" || (markdown && (c == '*' || c == '~')) -> {
                        j--
                    }

                    c == ')' && closes > opens -> {
                        closes--
                        j--
                    }

                    else -> {
                        break
                    }
                }
            }
            if (j <= i + scheme) return i + 1
            if (ascii && j < end && text[j] == '[') return urlText(i, j)
            add(i, j)
            return j
        }

        /** What starts at [i] in AsciiDoc: macros, references, anchors, passthroughs and code; else URL and e-mail. */
        private fun asciiAt(
            i: Int,
            c: Char,
        ): Int {
            val next = if (i + 1 < end) text[i + 1] else ' '
            return when {
                c == '\\' -> minOf(end, i + 2)
                c == '`' -> codeSpan(i)
                c == '+' -> plus(i)
                c == '{' -> attributeReference(i)
                c == '[' && next == '[' -> anchor(i)
                c == '[' -> attributeList(i)
                c == '<' && next == '<' -> crossReference(i)
                c == ']' || c == '>' -> asciiCloser(i)
                c == '@' -> email(i)
                c.isLetter() && (i == start || !text[i - 1].isLetterOrDigit()) -> word(i)
                else -> i + 1
            }
        }

        /** A word at its start: an inline macro (`xref:`), a URL, or nothing; the whole word is skipped. */
        private fun word(i: Int): Int {
            var w = i
            while (w < end && text[w].isLetterOrDigit()) w++
            var name = w
            val limit = minOf(end, i + MAX_NAME)
            while (name < limit && (text[name].isLetterOrDigit() || text[name] == '_' || text[name] == '-')) name++
            if (name < end && text[name] == ':') {
                val macro = macro(i, name)
                if (macro != NO_MACRO) return macro
            }
            val after = url(i)
            return if (after > i + 1) after else w
        }

        /** `name:target[text]` with the macro name from [from] to [colon]: where the scan goes on, or [NO_MACRO]. */
        private fun macro(
            from: Int,
            colon: Int,
        ): Int {
            val name = text.substring(from, colon)
            val lower = name.lowercase()
            val custom = lower !in TEXT_MACROS && lower !in WHOLE_MACROS
            val translatable =
                when {
                    lower in TEXT_MACROS -> true
                    !custom -> false
                    isCustomName(name) -> false
                    else -> return NO_MACRO
                }
            val open = bracketOrSpace.next(colon + 1)
            if (open < 0 || text[open] != '[' || (custom && open == colon + 1)) return NO_MACRO
            val close = closingBracket.next(open + 1)
            if (close < 0 || close - open > MAX_LABEL) return NO_MACRO
            return bracketed(from, open, close, translatable)
        }

        /** A macro name of the document's own: lower case letters, digits, `_` and `-`, starting with a letter. */
        private fun isCustomName(name: String) = CUSTOM_NAME.matcher(name).matches() && name !in URL_SCHEMES

        /** An attribute list `[.role]` or `[#id]` right before a mark (`#`, `*`, `_`, a backtick, `^`, `~`) that opens a span (no blank after it): kept. */
        private fun attributeList(i: Int): Int {
            val close = closingBracket.next(i + 1)
            if (close <= i + 1 || close - i > MAX_LABEL || close + 2 >= end || text[close + 1] !in MARKS ||
                text[close + 2].isWhitespace()
            ) {
                return i + 1
            }
            if ((i + 1 until close).any { text[it] == '[' }) return i + 1
            add(i, close + 1)
            return close + 1
        }

        /**
         * The macro from [from] with its `[` at [open] and `]` at [close]: kept whole, or (when [translatable] and the
         * text has no attribute, so no `=`) only the part up to `[` and the `]`, the text between them stays prose.
         */
        private fun bracketed(
            from: Int,
            open: Int,
            close: Int,
            translatable: Boolean,
        ): Int {
            if (translatable && close > open + 1 && (open + 1 until close).none { text[it] == '=' }) {
                add(from, open + 1)
                (closers ?: HashMap<Int, Int>().also { closers = it })[close] = close + 1
                return open + 1
            }
            add(from, close + 1)
            return close + 1
        }

        /** A URL followed by `[text]` at [bracket]: like a macro. */
        private fun urlText(
            from: Int,
            bracket: Int,
        ): Int {
            val close = closingBracket.next(bracket + 1)
            if (close < 0 || close - bracket > MAX_LABEL) {
                add(from, bracket)
                return bracket
            }
            return bracketed(from, bracket, close, true)
        }

        /** The `]` or `>>` that ends a macro's or cross reference's translated text. */
        private fun asciiCloser(i: Int): Int {
            closers?.remove(i)?.let {
                add(i, it)
                return it
            }
            return i + 1
        }

        /** `{name}`, an attribute reference, or a link whose target starts with one. */
        private fun attributeReference(i: Int): Int {
            var j = i + 1
            if (j >= end || !(text[j].isLetterOrDigit() || text[j] == '_')) return i + 1
            while (j < end && (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == '-' || text[j] == ':')) j++
            if (j >= end || text[j] != '}') return i + 1
            // `{url}target[text]` is a link like `https://x[text]`; the target holds no blank.
            val open = bracketOrSpace.next(j + 1)
            if (open >= 0 && text[open] == '[') return urlText(i, open)
            add(i, j + 1)
            return j + 1
        }

        /** An inline anchor `[[id]]` or `[[id,text]]`. */
        private fun anchor(i: Int): Int {
            val close = anchorClose.next(i + 2)
            if (close <= i + 2 || close - i > MAX_LABEL) return i + 1
            add(i, close + 2)
            return close + 2
        }

        /** A cross reference `<<id>>`, or `<<id,text>>` whose text stays prose. */
        private fun crossReference(i: Int): Int {
            val close = referenceClose.next(i + 2)
            if (close <= i + 2 || close - i > MAX_LABEL) return i + 1
            val comma = (i + 2 until close).firstOrNull { text[it] == ',' }
            if (comma == null || comma == close - 1 || comma == i + 2) {
                add(i, close + 2)
                return close + 2
            }
            add(i, comma + 1)
            (closers ?: HashMap<Int, Int>().also { closers = it })[close] = close + 2
            return comma + 1
        }

        /** A passthrough `+text+`, `++text++` or `+++text+++`. */
        private fun plus(i: Int): Int {
            var run = i
            while (run < end && text[run] == '+') run++
            val closing = plusClosers()[i] ?: return run
            val closeEnd = closing + (run - i)
            add(i, closeEnd)
            return closeEnd
        }

        /** Start of each plus run that may open a passthrough to the next run of its length that may close one. */
        private fun plusClosers(): HashMap<Int, Int> {
            plusClosers?.let { return it }
            val starts = ArrayList<Int>()
            val lengths = ArrayList<Int>()
            var i = start
            while (i < end) {
                if (text[i] != '+') {
                    i++
                    continue
                }
                var run = i
                while (run < end && text[run] == '+') run++
                if ((i == start || text[i - 1] != '\\') && run - i <= MAX_PASSTHROUGH) {
                    starts += i
                    lengths += run - i
                }
                i = run
            }
            val closers = HashMap<Int, Int>()
            val latest = HashMap<Int, Int>()
            for (k in starts.indices.reversed()) {
                val from = starts[k]
                val to = from + lengths[k]
                val single = lengths[k] == 1
                val before = if (from > start) text[from - 1] else ' '
                val after = if (to < end) text[to] else ' '
                val opens = to < end && !after.isWhitespace() && (!single || !before.isLetterOrDigit())
                val closes = from > start && !before.isWhitespace() && (!single || !after.isLetterOrDigit())
                if (opens) latest[lengths[k]]?.let { closers[from] = it }
                if (closes) latest[lengths[k]] = from
            }
            plusClosers = closers
            return closers
        }

        /** The first index at or after a start that [hit] matches, or -1; asked with growing starts, so linear. */
        private inner class Search(
            val hit: (Int) -> Boolean,
        ) {
            private var searchedFrom = Int.MAX_VALUE
            private var found = NOT_SEARCHED

            fun next(from: Int): Int {
                if (found != NOT_SEARCHED && from >= searchedFrom && (found == -1 || found >= from)) return found
                var i = from
                while (i < end && !hit(i)) i++
                found = if (i < end) i else -1
                searchedFrom = from
                return found
            }
        }

        private val bracketOrSpace = Search { text[it] == '[' || text[it].isWhitespace() }
        private val closingBracket = Search { text[it] == ']' && text[it - 1] != '\\' }
        private val anchorClose = Search { text.startsWith("]]", it) && it + 2 <= end }
        private val referenceClose = Search { text.startsWith(">>", it) && it + 2 <= end }

        private fun email(i: Int): Int {
            var from = i
            while (from > spanEnd && isLocal(text[from - 1])) from--
            if (from == i) return i + 1
            var j = i + 1
            while (j < end && (text[j].isLetterOrDigit() || text[j] == '-' || text[j] == '.')) j++
            while (j > i + 1 && (text[j - 1] == '.' || text[j - 1] == '-')) j--
            val lastDot = (j - 1 downTo i + 1).firstOrNull { text[it] == '.' } ?: return i + 1
            if (lastDot == i + 1 || j - lastDot - 1 < 2 || (lastDot + 1 until j).any { !text[it].isLetter() }) {
                return i + 1
            }
            add(from, j)
            return j
        }

        private fun isLocal(c: Char) = c.isLetterOrDigit() || c in "._%+-"
    }
}
