package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.fenceLanguage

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
    override fun highlight(text: String): List<HighlightSpan> = Scan(text, 0).run()

    /** The language of the next block or paragraph, from its block attribute line; `null` if it names none. */
    private class Source(
        val language: String?,
    )

    private inner class Scan(
        val text: String,
        val depth: Int,
    ) {
        val spans = ArrayList<HighlightSpan>()
        val inlines = AsciidocInlines(text, spans)

        /** Whether the line being scanned continues the inline text of its paragraph. */
        var inlineLine = false

        /** Whether the next line may start a block: after a blank line, a block line or the start of the text. */
        var paragraphStart = true

        /** The `[source,...]` or diagram attribute line that applies to the next block or paragraph. */
        var source: Source? = null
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
            inlineLine = false
            scanLine()
            if (!inlineLine) inlines.flush()
        }

        fun scanLine() {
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
                text.startsWith("//", start) -> {
                    comment(start, end)
                }

                start == indent && delimiter(start, end) -> {}

                start == indent && text[start] == '[' && isAttributeLine(start, end) -> {
                    attributeLine(start, end)
                }

                start == indent && paragraphStart -> {
                    blockStart(start, end)
                }

                else -> {
                    textLine(start, end, labelled = false)
                }
            }
        }

        /** A `//` line comment, or a `////` block to its closing line. */
        fun comment(
            start: Int,
            end: Int,
        ) {
            if (end - start >= 4 && isRun(start, end, '/')) {
                val close = closingLine(i) { lineStart, lineEnd -> sameLine(lineStart, lineEnd, start, end) }
                val blockEnd = if (close < 0) trimmedEnd(text.length) else trimmedEnd(lineEnd(close))
                add(start, blockEnd, TokenStyle.COMMENT)
                i = if (close < 0) text.length else minOf(lineEnd(close) + 1, text.length)
                paragraphStart = true
            } else if (end - start == 2 || text[start + 2] != '/') {
                add(start, end, TokenStyle.COMMENT)
                inlineLine = true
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

                source != null -> {
                    sourceParagraph(start, end)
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
                    textLine(start, end, labelled = true)
                }
            }
        }

        /** A line of paragraph text, after the admonition label if [labelled] and it has one. */
        fun textLine(
            start: Int,
            end: Int,
            labelled: Boolean,
        ) {
            inlines.feed(if (labelled) admonition(start, end) else start, end)
            paragraphStart = false
            inlineLine = true
        }

        /** Styles the admonition label at [start] if there is one; returns where the text after it starts. */
        fun admonition(
            start: Int,
            end: Int,
        ): Int {
            for (label in ADMONITIONS) {
                val colon = start + label.length
                if (text.startsWith(label, start) && colon < end && text[colon] == ':' &&
                    (colon + 1 == end || text[colon + 1] == ' ' || text[colon + 1] == '\t')
                ) {
                    add(start, colon + 1, TokenStyle.BUILTIN)
                    return colon + 1
                }
            }
            return start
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
            if (at < end && isAttributeNameChar(text[at], first = true)) {
                while (at < end && isAttributeNameChar(text[at], first = false)) at++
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
            sourceOf(start, end)?.let { source = it }
            paragraphStart = true
        }

        /** The source language the attribute line [start] to [end] names, as `[source,java]` or `[plantuml]`. */
        fun sourceOf(
            start: Int,
            end: Int,
        ): Source? {
            val parts = text.substring(start + 1, end - 1).split(',')
            val first = parts[0].trim()
            val style = first.takeWhile { it != '#' && it != '.' && it != '%' }
            return when {
                style == "source" -> Source(parts.getOrNull(1)?.let(::languageName))
                style == "plantuml" || style == "mermaid" -> Source(style)
                first.isEmpty() && parts.size > 1 -> languageName(parts[1])?.let { Source(it) }
                else -> null
            }
        }

        /** A positional attribute as a language name; `null` for a named attribute (`a=b`) or an empty one. */
        fun languageName(part: String): String? = part.trim().takeIf { it.isNotEmpty() && '=' !in it }

        /** The paragraph from [start] up to a blank line, highlighted as the language of [source]. */
        fun sourceParagraph(
            start: Int,
            end: Int,
        ) {
            val language = source?.language
            source = null
            var last = end
            while (i < text.length) {
                val newline = lineEnd(i)
                val lineEnd = trimmedLineEnd(i, newline)
                if (lineEnd == i) break
                last = lineEnd
                i = minOf(newline + 1, text.length)
            }
            content(start, last, language)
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

        /** The start of the first line from [from] whose text [from]..[to] satisfies [matches]; `-1` if none does. */
        fun closingLine(
            from: Int,
            matches: (Int, Int) -> Boolean,
        ): Int {
            var lineStart = from
            while (lineStart < text.length) {
                val newline = lineEnd(lineStart)
                if (matches(lineStart, trimmedLineEnd(lineStart, newline))) return lineStart
                lineStart = newline + 1
            }
            return -1
        }

        /** Whether the line [start] to [end] has exactly the text of [delimStart] to [delimEnd]. */
        fun sameLine(
            start: Int,
            end: Int,
            delimStart: Int,
            delimEnd: Int,
        ) = end - start == delimEnd - delimStart && text.regionMatches(start, text, delimStart, end - start)

        /** [end] without the line break before it. */
        fun withoutBreak(end: Int): Int {
            var at = end
            if (at > 0 && text[at - 1] == '\n') at--
            if (at > 0 && text[at - 1] == '\r') at--
            return at
        }

        /** A delimiter line of a block at [start] to [end], which starts it; `false` if the line is none. */
        fun delimiter(
            start: Int,
            end: Int,
        ): Boolean {
            val c = text[start]
            val length = end - start
            when {
                (c == '-' || c == '.') && length >= 4 && isRun(start, end, c) -> {
                    val language = source?.language
                    block(start, end, { from, to -> content(from, to, language) }) { lineStart, lineEnd ->
                        sameLine(lineStart, lineEnd, start, end)
                    }
                }

                c == '+' && length >= 4 && isRun(start, end, c) -> {
                    block(start, end, { from, to -> content(from, to, null) }) { lineStart, lineEnd ->
                        sameLine(lineStart, lineEnd, start, end)
                    }
                }

                (c == '=' || c == '*' || c == '_') && length >= 4 && isRun(start, end, c) -> {
                    add(start, end, TokenStyle.OPERATOR)
                    source = null
                    paragraphStart = true
                }

                c == '-' && length == 2 && text[start + 1] == '-' -> {
                    add(start, end, TokenStyle.OPERATOR)
                    source = null
                    paragraphStart = true
                }

                (c == '|' || c == ',' || c == ':' || c == '!') && length >= 4 && isRun(start + 1, end, '=') -> {
                    block(start, end, { _, _ -> }) { lineStart, lineEnd -> sameLine(lineStart, lineEnd, start, end) }
                }

                c == '`' -> {
                    return fence(start, end)
                }

                else -> {
                    return false
                }
            }
            return true
        }

        /** A backtick fence of at least three backticks and an info string without backticks. */
        fun fence(
            start: Int,
            end: Int,
        ): Boolean {
            var ticks = start
            while (ticks < end && text[ticks] == '`') ticks++
            val length = ticks - start
            if (length < 3 || text.indexOf('`', ticks).let { it in ticks until end }) return false
            val language = fenceLanguage(text.substring(ticks, end)).ifEmpty { source?.language }
            block(start, end, { from, to -> content(from, to, language) }) { lineStart, lineEnd ->
                lineEnd - lineStart >= length && isRun(lineStart, lineEnd, '`')
            }
            return true
        }

        /**
         * The block opened by the line [start] to [end] with its content up to the line [isClose] accepts, or to the
         * end of the text. The delimiter lines are operators, the content a string.
         */
        fun block(
            start: Int,
            end: Int,
            content: (Int, Int) -> Unit,
            isClose: (Int, Int) -> Boolean,
        ) {
            add(start, end, TokenStyle.OPERATOR)
            source = null
            val contentStart = i
            val close = closingLine(i, isClose)
            val contentEnd = withoutBreak(if (close < 0) text.length else close)
            if (contentEnd > contentStart) content(contentStart, contentEnd)
            if (close >= 0) {
                val closeEnd = lineEnd(close)
                add(close, trimmedLineEnd(close, closeEnd), TokenStyle.OPERATOR)
                i = minOf(closeEnd + 1, text.length)
            } else {
                i = text.length
            }
            paragraphStart = true
        }

        /**
         * The text from [from] to [to] highlighted as [language] if the lookup knows it, else as a string; AsciiDoc
         * inside AsciiDoc only to [MAX_DEPTH] levels, so that a nested text cannot recurse deeply.
         */
        fun content(
            from: Int,
            to: Int,
            language: String?,
        ) {
            val highlighter = language?.let(languages)
            if (highlighter == null || (highlighter === this@AsciidocHighlighter && depth >= MAX_DEPTH)) {
                add(from, to, TokenStyle.STRING)
                return
            }
            val sub = text.substring(from, to)
            val found =
                if (highlighter ===
                    this@AsciidocHighlighter
                ) {
                    Scan(sub, depth + 1).run()
                } else {
                    highlighter.highlight(sub)
                }
            for (span in found) spans += HighlightSpan(from + span.start, from + span.end, span.style)
        }

        /** The end of the line from [start] to [newline] without trailing blanks and carriage return. */
        fun trimmedLineEnd(
            start: Int,
            newline: Int,
        ): Int {
            var end = newline
            while (end > start && (text[end - 1] == '\r' || text[end - 1] == ' ' || text[end - 1] == '\t')) end--
            return end
        }
    }

    private companion object {
        /** How deep AsciiDoc source blocks of AsciiDoc nest. */
        const val MAX_DEPTH = 3

        val ADMONITIONS = listOf("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION")
    }
}
