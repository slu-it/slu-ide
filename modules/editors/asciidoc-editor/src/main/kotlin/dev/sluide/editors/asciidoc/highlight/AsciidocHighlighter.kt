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

    private inner class Scan(
        val text: String,
        val depth: Int,
    ) {
        val spans = ArrayList<HighlightSpan>()
        val lines = AsciidocLines(text)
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

                start == indent && text[start] == '[' && lines.isAttributeLine(start, end) -> {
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
            if (end - start >= 4 && lines.isRun(start, end, '/')) {
                val close =
                    lines.closingLine(
                        i,
                    ) { lineStart, lineEnd -> lines.sameLine(lineStart, lineEnd, start, end) }
                val blockEnd = if (close < 0) lines.trimmedEnd(text.length) else lines.trimmedEnd(lines.lineEnd(close))
                add(start, blockEnd, TokenStyle.COMMENT)
                i = if (close < 0) text.length else minOf(lines.lineEnd(close) + 1, text.length)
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

                (c == '=' || c == '#') && lines.isSectionTitle(start, end) -> {
                    add(start, end, TokenStyle.KEYWORD)
                }

                c == ':' && attributeEntry(start, end) -> {}

                (c == '\'' && end - start >= 3 && lines.isRun(start, end, '\'')) ||
                    (end - start == 3 && lines.isRun(start, end, '<')) -> {
                    add(start, end, TokenStyle.OPERATOR)
                }

                else -> {
                    textLine(start, end, labelled = true)
                }
            }
        }

        /**
         * A line of paragraph text, an item of a list, a list continuation: after the admonition label if
         * [labelled] and it has one, with a hard line break at its end.
         */
        fun textLine(
            start: Int,
            end: Int,
            labelled: Boolean,
        ) {
            var indent = start
            while (text[indent] == ' ' || text[indent] == '\t') indent++
            inlineLine = true
            paragraphStart = false
            if (end - indent == 1 && text[indent] == '+') {
                add(indent, end, TokenStyle.OPERATOR)
                inlineLine = false
                paragraphStart = true
                return
            }
            val breaks = end - start >= 2 && text[end - 1] == '+' && text[end - 2] == ' '
            val contentEnd = if (breaks) end - 1 else end
            val marker = lines.listMarkerEnd(indent, end)
            val description = if (marker < 0) lines.descriptionMarker(indent, end) else null
            if (marker >= 0 || description != null) inlines.flush()
            when {
                marker >= 0 -> {
                    add(indent, marker, TokenStyle.OPERATOR)
                    inlines.feed(marker, contentEnd)
                }

                description != null -> {
                    inlines.feed(indent, description.first)
                    add(description.first, description.last + 1, TokenStyle.OPERATOR)
                    inlines.feed(description.last + 1, contentEnd)
                }

                else -> {
                    inlines.feed(if (labelled) admonition(start, end) else start, contentEnd)
                }
            }
            if (breaks) add(end - 1, end, TokenStyle.OPERATOR)
        }

        /**
         * The cells of a table from [from] to [to]: the separators [separator] and the specs before them are
         * operators, the content of `a` cells is AsciiDoc, the content of the others is prose.
         */
        fun cells(
            from: Int,
            to: Int,
            separator: Char,
        ) {
            var contentStart = from
            var asciidoc = false
            var at = from
            while (true) {
                val p = text.indexOf(separator, at)
                if (p < 0 || p >= to) break
                at = p + 1
                if (p > from && text[p - 1] == '\\') continue
                var specStart = p
                while (specStart > contentStart && text[specStart - 1] in CELL_SPEC) specStart--
                if (specStart < p && specStart > 0 && !text[specStart - 1].isWhitespace()) specStart = p
                cell(contentStart, specStart, asciidoc)
                add(specStart, p + 1, TokenStyle.OPERATOR)
                asciidoc = specStart < p && text[p - 1] == 'a'
                contentStart = p + 1
            }
            cell(contentStart, to, asciidoc)
        }

        /** The content of a cell from [from] to [to]: AsciiDoc if [asciidoc], else prose by lines. */
        fun cell(
            from: Int,
            to: Int,
            asciidoc: Boolean,
        ) {
            if (to <= from) return
            if (asciidoc) {
                if (depth >= MAX_DEPTH) return
                for (span in Scan(text.substring(from, to), depth + 1).run()) {
                    spans += HighlightSpan(from + span.start, from + span.end, span.style)
                }
                return
            }
            var lineStart = from
            while (lineStart < to) {
                val newline = minOf(lines.lineEnd(lineStart), to)
                val end = lines.trimmedLineEnd(lineStart, newline)
                if (end == lineStart) inlines.flush() else inlines.feed(lineStart, end)
                lineStart = newline + 1
            }
            inlines.flush()
        }

        /** Styles the admonition label at [start] if there is one; returns where the text after it starts. */
        fun admonition(
            start: Int,
            end: Int,
        ): Int {
            for (label in AsciidocLines.ADMONITIONS) {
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
                valueEnd = lines.trimmedEnd(lines.lineEnd(i))
                i = minOf(lines.lineEnd(i) + 1, text.length)
                if (valueEnd <= valueStart) return
            }
        }

        fun attributeLine(
            start: Int,
            end: Int,
        ) {
            val label = AsciidocLines.ADMONITIONS.firstOrNull { lines.isLabelAt(it, start + 1, end) }
            if (label == null) {
                add(start, end, TokenStyle.ANNOTATION)
            } else {
                add(start, start + 1, TokenStyle.ANNOTATION)
                add(start + 1, start + 1 + label.length, TokenStyle.BUILTIN)
                add(start + 1 + label.length, end, TokenStyle.ANNOTATION)
            }
            lines.sourceOf(start, end)?.let { source = it }
            paragraphStart = true
        }

        /** The paragraph from [start] up to a blank line, highlighted as the language of [source]. */
        fun sourceParagraph(
            start: Int,
            end: Int,
        ) {
            val language = source?.language
            source = null
            var last = end
            while (i < text.length) {
                val newline = lines.lineEnd(i)
                val lineEnd = lines.trimmedLineEnd(i, newline)
                if (lineEnd == i) break
                last = lineEnd
                i = minOf(newline + 1, text.length)
            }
            content(start, last, language)
            paragraphStart = true
        }

        /** A delimiter line of a block at [start] to [end], which starts it; `false` if the line is none. */
        fun delimiter(
            start: Int,
            end: Int,
        ): Boolean {
            val c = text[start]
            val length = end - start
            when {
                (c == '-' || c == '.') && length >= 4 && lines.isRun(start, end, c) -> {
                    val language = source?.language
                    block(start, end, { from, to -> content(from, to, language) }) { lineStart, lineEnd ->
                        lines.sameLine(lineStart, lineEnd, start, end)
                    }
                }

                c == '+' && length >= 4 && lines.isRun(start, end, c) -> {
                    block(start, end, { from, to -> content(from, to, null) }) { lineStart, lineEnd ->
                        lines.sameLine(lineStart, lineEnd, start, end)
                    }
                }

                (c == '=' || c == '*' || c == '_') && length >= 4 && lines.isRun(start, end, c) -> {
                    add(start, end, TokenStyle.OPERATOR)
                    source = null
                    paragraphStart = true
                }

                c == '-' && length == 2 && text[start + 1] == '-' -> {
                    add(start, end, TokenStyle.OPERATOR)
                    source = null
                    paragraphStart = true
                }

                (c == '|' || c == '!') && length >= 4 && lines.isRun(start + 1, end, '=') -> {
                    block(start, end, { from, to -> cells(from, to, c) }) { lineStart, lineEnd ->
                        lines.sameLine(lineStart, lineEnd, start, end)
                    }
                }

                (c == ',' || c == ':') && length >= 4 && lines.isRun(start + 1, end, '=') -> {
                    block(
                        start,
                        end,
                        { _, _ -> },
                    ) { lineStart, lineEnd -> lines.sameLine(lineStart, lineEnd, start, end) }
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
                lineEnd - lineStart >= length && lines.isRun(lineStart, lineEnd, '`')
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
            val close = lines.closingLine(i, isClose)
            val contentEnd = lines.withoutBreak(if (close < 0) text.length else close)
            if (contentEnd > contentStart) content(contentStart, contentEnd)
            if (close >= 0) {
                val closeEnd = lines.lineEnd(close)
                add(close, lines.trimmedLineEnd(close, closeEnd), TokenStyle.OPERATOR)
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
    }

    private companion object {
        /** How deep AsciiDoc source blocks of AsciiDoc nest. */
        const val MAX_DEPTH = 3
        const val CELL_SPEC = "0123456789.+*<>^adehlmsv"
    }
}
