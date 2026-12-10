package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TokenStyle

/**
 * Highlights AsciiDoc in one linear pass that never flags an error (ADR 0031, 0099): block structure by lines
 * (titles, attribute entries and lines, delimited blocks, lists, tables), inline marks, macros and references by
 * [AsciidocInlines] over the lines of a paragraph. The styles follow Markdown's: titles and bold `keyword`, italic
 * `type`, code `string`, links `attribute`.
 *
 * The content of a verbatim block is highlighted by the language of the nearest block attribute line before it
 * (`[source,java]`, `[plantuml]`) when [languages] knows it, else it is a `string`.
 */
internal class AsciidocHighlighter(
    private val languages: (String) -> SyntaxHighlighter?,
) : SyntaxHighlighter {
    override fun highlight(text: String): List<HighlightSpan> = Scan(text).run()

    private class Scan(
        val text: String,
    ) {
        val spans = ArrayList<HighlightSpan>()

        /** Whether the next line may start a block: after a blank line, a block line or the start of the text. */
        var paragraphStart = true
        var i = 0

        fun run(): List<HighlightSpan> {
            while (i < text.length) line()
            return spans
        }

        fun add(
            start: Int,
            end: Int,
            style: TokenStyle,
        ) {
            if (end > start) spans += HighlightSpan(start, end, style)
        }

        fun line() {
            val start = i
            val newline = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            i = minOf(newline + 1, text.length)
            var end = newline
            while (end > start && (text[end - 1] == '\r' || text[end - 1] == ' ' || text[end - 1] == '\t')) end--
            var indent = start
            while (indent < end && (text[indent] == ' ' || text[indent] == '\t')) indent++
            if (indent == end) {
                paragraphStart = true
                return
            }
            when {
                text.startsWith("//", start) -> comment(start, end)
                start == indent && text[start] == '[' && isAttributeLine(start, end) -> attributeLine(start, end)
                start == indent && paragraphStart -> blockStart(start, end)
                else -> paragraphStart = false
            }
        }

        /** A `//` line comment, or a `////` block to its closing line. */
        fun comment(
            start: Int,
            end: Int,
        ) {
            if (end - start >= 4 && isRun(start, end, '/')) {
                val close = closingLine(i, start, end)
                val blockEnd = if (close < 0) trimmedEnd(text.length) else trimmedEnd(lineEnd(close))
                add(start, blockEnd, TokenStyle.COMMENT)
                i = if (close < 0) text.length else minOf(lineEnd(close) + 1, text.length)
                paragraphStart = true
            } else if (end - start == 2 || text[start + 2] != '/') {
                add(start, end, TokenStyle.COMMENT)
            } else {
                paragraphStart = false
            }
        }

        /** Lines that only start a block at a paragraph start: titles, entries, breaks, admonitions. */
        fun blockStart(
            start: Int,
            end: Int,
        ) {
            val c = text[start]
            when {
                c == '.' && end - start > 1 && text[start + 1] != '.' && !text[start + 1].isWhitespace() -> {
                    add(start, end, TokenStyle.ANNOTATION)
                }

                (c == '=' || c == '#') && isSectionTitle(start, end) -> {
                    add(start, end, TokenStyle.KEYWORD)
                }

                c == ':' && attributeEntry(start, end) -> {}

                (c == '\'' && end - start >= 3 && isRun(start, end, '\'')) ||
                    (end - start == 3 && isRun(start, end, '<')) -> {
                    add(start, end, TokenStyle.OPERATOR)
                }

                else -> {
                    admonition(start, end)
                    paragraphStart = false
                }
            }
        }

        fun admonition(
            start: Int,
            end: Int,
        ) {
            for (label in ADMONITIONS) {
                val colon = start + label.length
                if (text.startsWith(label, start) && colon < end && text[colon] == ':' &&
                    (colon + 1 == end || text[colon + 1] == ' ' || text[colon + 1] == '\t')
                ) {
                    add(start, colon + 1, TokenStyle.BUILTIN)
                    return
                }
            }
        }

        fun isSectionTitle(
            start: Int,
            end: Int,
        ): Boolean {
            var marker = start
            while (marker < end && text[marker] == text[start]) marker++
            return marker - start <= 6 && marker + 1 < end && (text[marker] == ' ' || text[marker] == '\t')
        }

        /** `:name:`, `:name!:` or `:!name:` followed by a value, which may continue on the next lines. */
        fun attributeEntry(
            start: Int,
            end: Int,
        ): Boolean {
            var at = start + 1
            if (at < end && text[at] == '!') at++
            val nameStart = at
            if (at < end && isNameChar(text[at], first = true)) {
                while (at < end && isNameChar(text[at], first = false)) at++
            }
            if (at == nameStart) return false
            if (at < end && text[at] == '!') at++
            if (at >= end || text[at] != ':') return false
            at++
            if (at < end && text[at] != ' ' && text[at] != '\t') return false
            add(start, at, TokenStyle.PROPERTY)
            value(at, end)
            return true
        }

        /** The value from [from] to [end] of its line, and, while a line ends with ` \` or ` +`, the next lines. */
        fun value(
            from: Int,
            end: Int,
        ) {
            var valueStart = from
            var valueEnd = end
            while (true) {
                while (valueStart < valueEnd && (text[valueStart] == ' ' || text[valueStart] == '\t')) valueStart++
                add(valueStart, valueEnd, TokenStyle.STRING)
                val continued =
                    valueEnd - valueStart >= 2 && text[valueEnd - 2] == ' ' &&
                        (text[valueEnd - 1] == '\\' || text[valueEnd - 1] == '+')
                if (!continued || i >= text.length) return
                valueStart = i
                valueEnd = trimmedEnd(lineEnd(i))
                i = minOf(lineEnd(i) + 1, text.length)
                if (valueEnd <= valueStart) return
            }
        }

        fun isNameChar(
            c: Char,
            first: Boolean,
        ) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || (!first && c == '-')

        /** Whether [start] to [end] is one `[...]` whose first closing bracket is the last character. */
        fun isAttributeLine(
            start: Int,
            end: Int,
        ): Boolean {
            if (text[end - 1] != ']') return false
            var depth = 0
            for (at in start until end) {
                if (text[at] == '[') {
                    depth++
                } else if (text[at] == ']') {
                    depth--
                }
                if (depth == 0) return at == end - 1
            }
            return false
        }

        fun attributeLine(
            start: Int,
            end: Int,
        ) {
            val label = ADMONITIONS.firstOrNull { isLabelAt(it, start + 1, end) }
            if (label == null) {
                add(start, end, TokenStyle.ANNOTATION)
            } else {
                add(start, start + 1, TokenStyle.ANNOTATION)
                add(start + 1, start + 1 + label.length, TokenStyle.BUILTIN)
                add(start + 1 + label.length, end, TokenStyle.ANNOTATION)
            }
            paragraphStart = true
        }

        /** Whether [label] is at [at] and followed by `]` or `,`. */
        fun isLabelAt(
            label: String,
            at: Int,
            end: Int,
        ): Boolean {
            val after = at + label.length
            return text.startsWith(label, at) && after < end && (text[after] == ']' || text[after] == ',')
        }

        fun isRun(
            start: Int,
            end: Int,
            c: Char,
        ): Boolean {
            for (at in start until end) if (text[at] != c) return false
            return true
        }

        fun lineEnd(from: Int): Int = text.indexOf('\n', from).let { if (it < 0) text.length else it }

        /** [end] without the carriage return before it. */
        fun trimmedEnd(end: Int): Int = if (end > 0 && text[end - 1] == '\r') end - 1 else end

        /**
         * The start of the first line from [from] that is exactly the delimiter [delimStart] to [delimEnd]; `-1` if
         * there is none.
         */
        fun closingLine(
            from: Int,
            delimStart: Int,
            delimEnd: Int,
        ): Int {
            var lineStart = from
            val length = delimEnd - delimStart
            while (lineStart < text.length) {
                val newline = lineEnd(lineStart)
                var end = newline
                while (end > lineStart &&
                    (text[end - 1] == '\r' || text[end - 1] == ' ' || text[end - 1] == '\t')
                ) {
                    end--
                }
                if (end - lineStart == length && text.regionMatches(lineStart, text, delimStart, length)) {
                    return lineStart
                }
                lineStart = newline + 1
            }
            return -1
        }
    }

    private companion object {
        val ADMONITIONS = listOf("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION")
    }
}
