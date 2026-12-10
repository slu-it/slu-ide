package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.asciidoc.highlight.AsciidocLines
import dev.sluide.editors.markupediting.WordCountResult
import dev.sluide.editors.markupediting.WordCounter
import dev.sluide.editors.markupediting.WordRules
import javafx.scene.control.IndexRange

/**
 * The word count of an AsciiDoc source (ADR 0212): an exact line scan, linear and never throwing, that feeds the prose
 * to [WordRules] and the selection as a fragment of its own. FX-free.
 *
 * No words: delimited listing, literal, passthrough, comment and stem blocks, fences, the paragraph after a `[source]`,
 * `[listing]`, `[literal]`, `[pass]` or `[stem]` attribute line, indented literal paragraphs, `//` comments, attribute
 * entries, attribute lines, preprocessor directives, the author and revision lines of the document header, block
 * macros (but the alt text of `image::`), table delimiters and cell specs, list markers and checkboxes, section
 * markers, admonition labels, callout markers and delimiter lines. The inline text, where marks, anchors, references,
 * URLs and macro targets are no words, is [AsciidocInlineWords]'s.
 *
 * Known limits: the content of an `a` table cell is prose, not AsciiDoc; the content of inline `stem:[...]` and
 * `pass:[...]` counts; `<<id>>` without a label counts nothing, where Asciidoctor shows the title of its target.
 */
internal object AsciidocWordCounter : WordCounter {
    override fun count(
        text: String,
        selection: IndexRange,
    ): WordCountResult = WordCountResult(words(text), selectedWords(text, selection))

    /** The words of [text]. */
    fun words(text: String): Int = Scan(text).run()

    /**
     * The words of the [selection] of [text], counted as an AsciiDoc fragment of its own; none without a selection. The
     * range is clamped to [text].
     */
    fun selectedWords(
        text: String,
        selection: IndexRange,
    ): Int? {
        if (selection.length == 0) return null
        val start = selection.start.coerceIn(0, text.length)
        val end = selection.end.coerceIn(start, text.length)
        return words(text.substring(start, end))
    }

    private val VERBATIM_STYLES =
        setOf(
            "source",
            "listing",
            "literal",
            "pass",
            "stem",
            "latexmath",
            "asciimath",
            "comment",
            "plantuml",
            "mermaid",
        )

    private class Scan(
        val text: String,
    ) {
        val lines = AsciidocLines(text)
        val flow = StringBuilder()
        var i = 0

        /** Whether the next line may start a block: after a blank line, a block line or the start of the text. */
        var paragraphStart = true
            set(value) {
                field = value
                if (value) inlines.endParagraph()
            }

        /**
         * What the document header still has: after a `= Title` that is the first block, an author line, then a revision
         * line, each after any comments and attribute entries; a blank line ends the header.
         */
        var header = Header.NONE

        /** Whether a block came before: blank lines, comments, entries, attribute lines and directives are none. */
        var contentSeen = false

        val inlines = AsciidocInlineWords(text, flow)

        /** Whether the attribute line before names a verbatim style, which makes the next block no words. */
        var verbatim = false

        /**
         * Whether the lines belong to a list item: its first line had a marker, or a `+` attached the block to it. A
         * marker line starts the next item then; after the text of any other paragraph it is text of that paragraph.
         */
        var listItem = false

        /** Whether a `+` attached the block that starts next to the list item before it. */
        var attached = false

        /** The example, sidebar, quote and open blocks that are open, innermost last. */
        val blocks = ArrayList<Block>()

        fun run(): Int {
            while (i < text.length) line()
            return WordRules.count(inlines.words())
        }

        fun line() {
            val start = i
            val newline = lines.lineEnd(start)
            i = lines.nextLine(newline)
            val end = lines.trimmedLineEnd(start, newline)
            val indent = lines.indentEnd(start, end)
            if (indent == end) {
                paragraphStart = true
                attached = false
                header = Header.NONE
                return
            }
            if (comment(start, end)) return
            if (lines.isDirective(start, end)) return
            if (header != Header.NONE && headerLine(start, end)) return
            if (delimiter(start, end)) return
            if (lines.isAttributeLine(start, end)) {
                attributeLine(start, end)
            } else if (!paragraphStart) {
                textLine(start, end, labelled = false)
            } else if (indent > start && lines.listMarkerEnd(indent, end) < 0 &&
                lines.descriptionMarker(indent, end) == null
            ) {
                skipParagraph()
            } else {
                blockStart(start, end)
            }
        }

        /** A `//` comment line or `////` block at [start] to [end]; `false` for a line of three slashes and text. */
        fun comment(
            start: Int,
            end: Int,
        ): Boolean {
            if (end - start >= 4 && lines.isRun(start, end, '/')) {
                skipBlock { from, to -> lines.sameLine(from, to, start, end) }
                return true
            }
            return isLineComment(start)
        }

        /** Whether the line at [start] is a `//` comment line: two slashes and no third. */
        fun isLineComment(start: Int) = text.startsWith("//", start) && !text.startsWith("///", start)

        /** A delimiter line of a block at [start] to [end]; `false` if the line is none. */
        fun delimiter(
            start: Int,
            end: Int,
        ): Boolean {
            val c = text[start]
            val length = end - start
            val sameLine = { from: Int, to: Int -> lines.sameLine(from, to, start, end) }
            when {
                (c == '-' || c == '.' || c == '+') && length >= 4 && lines.isRun(start, end, c) -> {
                    skipBlock(sameLine)
                }

                c == '-' && length == 2 && text[start + 1] == '-' -> {
                    if (verbatim) skipBlock(sameLine) else compound(start, end)
                }

                (c == '=' || c == '*' || c == '_') && length >= 4 && lines.isRun(start, end, c) -> {
                    compound(start, end)
                }

                (c == '|' || c == '!') && length >= 4 && lines.isRun(start + 1, end, '=') -> {
                    table(c, sameLine)
                }

                (c == ',' || c == ':') && length >= 4 && lines.isRun(start + 1, end, '=') -> {}

                else -> {
                    return fence(start, end)
                }
            }
            contentSeen = true
            verbatim = false
            paragraphStart = true
            return true
        }

        /**
         * The delimiter line of an example, sidebar, quote or open block at [start] to [end]: it closes the innermost
         * open block if it is that block's line, else it opens one. The lines inside are no list item's; after the
         * closing line the list item that a `+` attached the block to goes on.
         */
        fun compound(
            start: Int,
            end: Int,
        ) {
            val open = blocks.lastOrNull()
            if (open != null && lines.sameLine(start, end, open.start, open.end)) {
                blocks.removeAt(blocks.lastIndex)
                listItem = open.inItem
                attached = open.inItem
            } else {
                blocks += Block(start, end, attached && listItem)
                listItem = false
            }
        }

        /** A fence of exactly three backticks and an info string without backticks; `false` if the line is none. */
        fun fence(
            start: Int,
            end: Int,
        ): Boolean {
            var ticks = start
            while (ticks < end && text[ticks] == '`') ticks++
            if (ticks - start != 3) return false
            for (at in ticks until end) if (text[at] == '`') return false
            skipBlock { from, to -> to - from == 3 && lines.isRun(from, to, '`') }
            contentSeen = true
            verbatim = false
            paragraphStart = true
            return true
        }

        /** Skips the lines after the opening one up to and with the first line [isClose] accepts, or to the end. */
        fun skipBlock(isClose: (Int, Int) -> Boolean) {
            val close = lines.closingLine(i, isClose)
            i = if (close < 0) text.length else lines.nextLine(lines.lineEnd(close))
        }

        /** Skips the lines up to the next blank one, the end of the paragraph that began at a block start. */
        fun skipParagraph() {
            while (i < text.length) {
                val newline = lines.lineEnd(i)
                val end = lines.trimmedLineEnd(i, newline)
                if (lines.indentEnd(i, end) == end) break
                i = lines.nextLine(newline)
            }
            verbatim = false
            contentSeen = true
        }

        /** The cells of a table after its opening line, up to the line [isClose] accepts, or to the end. */
        fun table(
            separator: Char,
            isClose: (Int, Int) -> Boolean,
        ) {
            inlines.endParagraph()
            val close = lines.closingLine(i, isClose)
            val stop = if (close < 0) text.length else close
            while (i < stop) {
                val start = i
                val newline = lines.lineEnd(start)
                i = lines.nextLine(newline)
                val end = lines.trimmedLineEnd(start, newline)
                if (!isLineComment(start)) cells(start, end, separator)
            }
            i = if (close < 0) text.length else lines.nextLine(lines.lineEnd(close))
        }

        /**
         * The cell text of the table line [start] to [end]: what lies between its separators less their specs. A cell's
         * marks pair within it only; its text goes on over the lines up to the next separator.
         */
        fun cells(
            start: Int,
            end: Int,
            separator: Char,
        ) {
            var contentStart = start
            for (p in start until end) {
                if (text[p] != separator) continue
                inline(contentStart, specStart(start, contentStart, p))
                inlines.endParagraph()
                contentStart = p + 1
            }
            inline(contentStart, end)
        }

        /**
         * Where the spec of the cell that ends at the separator [separator] begins: at the start of the line the whole
         * text before it if that is a spec (`2+`, `^.>a`), else, after a blank, the last run of spec characters that
         * is one (Asciidoctor's `CellSpecStartRx` and `CellSpecEndRx`); [separator] if there is none. A character that
         * is no spec character precedes the text of a cell: the separator before it or the line break.
         */
        fun specStart(
            lineStart: Int,
            contentStart: Int,
            separator: Int,
        ): Int {
            if (contentStart == lineStart) {
                val blanks = lines.indentEnd(lineStart, separator)
                if (isCellSpec(blanks, separator)) return lineStart
            }
            var at = separator
            while (text[at - 1] in CELL_SPEC_CHARS) at--
            val blank = text[at - 1] == ' ' || text[at - 1] == '\t'
            return if (blank && isCellSpec(at, separator)) at else separator
        }

        /**
         * Whether [from] to [to] is a cell spec, possibly empty: a span or duplication factor (`2`, `.3`, `2.3`) and
         * `*` or `+`, an alignment (`<`, `^.>`, `.^`) and one style letter.
         */
        fun isCellSpec(
            from: Int,
            to: Int,
        ): Boolean {
            fun ch(k: Int) = if (k < to) text[k] else ' '
            var at = from
            var digits = at
            while (ch(digits).isDigit()) digits++
            var factorEnd = digits
            if (ch(factorEnd) == '.') {
                var fraction = factorEnd + 1
                while (ch(fraction).isDigit()) fraction++
                if (digits > at || fraction > factorEnd + 1) factorEnd = fraction
            }
            if (factorEnd > at && (ch(factorEnd) == '*' || ch(factorEnd) == '+')) at = factorEnd + 1
            if (ch(at) == '.' && ch(at + 1) in "<^>") {
                at += 2
            } else if (ch(at) in "<^>") {
                at++
                if (ch(at) == '.') {
                    at++
                    if (ch(at) in "<^>") at++
                }
            }
            if (ch(at) in 'a'..'z') at++
            return at == to
        }

        fun attributeLine(
            start: Int,
            end: Int,
        ) {
            var styleEnd = start + 1
            while (styleEnd < end - 1 && text[styleEnd] !in ",#.%") styleEnd++
            val style = text.substring(start + 1, styleEnd).trim()
            if (style in VERBATIM_STYLES || lines.sourceOf(start, end) != null) verbatim = true
            paragraphStart = true
        }

        /**
         * A line of the document header after the title, at [start] to [end]: an attribute entry stays in the header; the
         * next line is the author line and then the revision line, unless it starts with `:` then. `false` if the line is
         * none of these and is scanned as usual.
         */
        fun headerLine(
            start: Int,
            end: Int,
        ): Boolean {
            if (text[start] == ':' && attributeEntry(start, end)) return true
            if (header == Header.REVISION && text[start] == ':') {
                header = Header.NONE
                return false
            }
            header = if (header == Header.AUTHOR) Header.REVISION else Header.NONE
            return true
        }

        /** The lines that only start a block at a paragraph start: titles, entries, macros, breaks, text. */
        fun blockStart(
            start: Int,
            end: Int,
        ) {
            val c = text[start]
            when {
                c == '.' && end - start > 1 && text[start + 1] != '.' && !text[start + 1].isWhitespace() -> {
                    inline(start + 1, end)
                    inlines.endParagraph()
                }

                (c == '=' || c == '#') && lines.isSectionTitle(start, end) -> {
                    var marker = start
                    while (text[marker] == c) marker++
                    inline(marker, end)
                    inlines.endParagraph()
                    header = if (!contentSeen && c == '=' && marker == start + 1) Header.AUTHOR else Header.NONE
                    contentSeen = true
                    verbatim = false
                }

                // Asciidoctor looks for sections only outside delimited blocks.
                c != ':' && blocks.isEmpty() && underlinedTitle(start, end) -> {}

                verbatim -> {
                    skipParagraph()
                }

                c == ':' && attributeEntry(start, end) -> {}

                (end - start >= 3 && lines.isRun(start, end, '\'')) ||
                    (end - start == 3 && lines.isRun(start, end, '<')) -> {
                    contentSeen = true
                }

                c.isLetter() && blockMacro(start, end) -> {
                    contentSeen = true
                }

                else -> {
                    textLine(start, end, labelled = true)
                }
            }
        }

        /** A title at [start] to [end] underlined by the next line; `false` if that is no underline of it. */
        fun underlinedTitle(
            start: Int,
            end: Int,
        ): Boolean {
            if (!lines.isTitleText(start, end)) return false
            val underlineEnd = lines.trimmedLineEnd(i, lines.lineEnd(i))
            val level = lines.underlineLevel(start, end, i, underlineEnd)
            if (level < 0) return false
            inline(start, end)
            inlines.endParagraph()
            header = if (!contentSeen && level == 0) Header.AUTHOR else Header.NONE
            contentSeen = true
            verbatim = false
            i = lines.nextLine(lines.lineEnd(i))
            return true
        }

        /**
         * `:name: value`, as Asciidoctor's `^:(!?\w[^:]*):(?:[ \t]+(.*))?$`: a name of anything but a colon that starts with
         * a word character (after an optional `!`), then a colon and a blank or the end. The value may continue on the
         * next lines.
         */
        fun attributeEntry(
            start: Int,
            end: Int,
        ): Boolean {
            var at = start + 1
            if (at < end && text[at] == '!') at++
            if (at >= end || !(text[at].isLetterOrDigit() || text[at] == '_')) return false
            while (at < end && text[at] != ':') at++
            if (at >= end) return false
            at++
            if (at < end && text[at] != ' ' && text[at] != '\t') return false
            var valueStart = at
            var valueEnd = end
            while (text[valueEnd - 2] == ' ' && (text[valueEnd - 1] == '\\' || text[valueEnd - 1] == '+')) {
                val newline = lines.lineEnd(i)
                valueStart = i
                valueEnd = lines.trimmedLineEnd(i, newline)
                if (valueEnd <= valueStart) break
                i = lines.nextLine(newline)
            }
            return true
        }

        /** A block macro line `name::target[attributes]`: only the alt text of an image counts; `false` if it is none. */
        fun blockMacro(
            start: Int,
            end: Int,
        ): Boolean {
            var nameEnd = start
            while (nameEnd < end && text[nameEnd].isLetter()) nameEnd++
            if (!text.startsWith("::", nameEnd)) return false
            var open = nameEnd
            while (open < end && text[open] != '[' && !text[open].isWhitespace()) open++
            if (open >= end || text[open] != '[') return false
            if (nameEnd - start == 5 && text.startsWith("image", start)) {
                var alt = open
                while (alt < end && text[alt] != ',' && text[alt] != ']') alt++
                inline(open + 1, alt)
                inlines.endParagraph()
            }
            return true
        }

        /**
         * A line of paragraph text, a list item or a continuation: its text after the marker or label. A list item's
         * marks pair within it only, and so do a description list term's. A marker line (also of a callout list) starts
         * an item only at a block start or in a list item; inside another paragraph its marker is text.
         */
        fun textLine(
            start: Int,
            end: Int,
            labelled: Boolean,
        ) {
            val indent = lines.indentEnd(start, end)
            contentSeen = true
            paragraphStart = false
            if (end - indent == 1 && text[indent] == '+') {
                paragraphStart = true
                attached = true
                return
            }
            val marker = lines.listMarkerEnd(indent, end).let { if (it < 0) calloutEnd(indent, end) else it }
            val term = if (marker < 0) lines.descriptionMarker(indent, end) else null
            val item = (marker >= 0 || term != null) && (labelled || listItem)
            if (item) {
                inlines.endParagraph()
                listItem = true
            } else if (labelled && !attached) {
                listItem = false
            }
            attached = false
            if (item && term != null) {
                inline(indent, term.first)
                inlines.endParagraph()
                inline(term.last + 1, end)
            } else {
                inline(if (item) marker else textStart(start, end, labelled), end)
            }
        }

        /**
         * The end of a callout list marker at [at] (`<1>`, `<.>`) followed by a blank, as Asciidoctor's
         * `CalloutListRx`; -1 if there is none.
         */
        fun calloutEnd(
            at: Int,
            end: Int,
        ): Int {
            if (text[at] != '<') return -1
            var close = at + 1
            if (close < end && text[close] == '.') {
                close++
            } else {
                while (close < end && text[close].isDigit()) close++
            }
            val spaced = close + 1 < end && text[close] == '>' && (text[close + 1] == ' ' || text[close + 1] == '\t')
            return if (close > at + 1 && spaced) close + 1 else -1
        }

        /** Where the text of the line [start] to [end] begins after an admonition label. */
        fun textStart(
            start: Int,
            end: Int,
            labelled: Boolean,
        ): Int {
            if (labelled) {
                for (label in AsciidocLines.ADMONITIONS) {
                    val colon = start + label.length
                    if (text.startsWith(label, start) && colon + 1 < end &&
                        (text[colon + 1] == ' ' || text[colon + 1] == '\t') &&
                        text[colon] == ':'
                    ) {
                        return colon + 1
                    }
                }
            }
            return start
        }

        fun inline(
            from: Int,
            to: Int,
        ) = inlines.append(from, to)
    }

    private enum class Header { NONE, AUTHOR, REVISION }

    /** An open block's delimiter line from [start] to [end], and whether a `+` attached it to a list item. */
    private class Block(
        val start: Int,
        val end: Int,
        val inItem: Boolean,
    )

    private const val CELL_SPEC_CHARS = "0123456789.*+<^>abcdefghijklmnopqrstuvwxyz"
}
