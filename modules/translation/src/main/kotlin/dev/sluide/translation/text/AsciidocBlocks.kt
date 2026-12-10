package dev.sluide.translation.text

import java.util.regex.Pattern

/**
 * The block level of the AsciiDoc mode: finds the stretches of [text] that hold text to translate, line by line with
 * exact offsets, like [MarkdownBlocks]. Everything else is not part of any stretch and so stays verbatim: the
 * document header after the title (author, revision, attribute entries), attribute entry lines, block attribute
 * lines (`[source,java]`, `[[id]]`), comments and comment blocks, listing, literal and passthrough blocks, a
 * paragraph under a `[source]`-like style or indented as a literal, block macros (`image::`, `include::`,
 * `ifdef::`), page and thematic breaks, the delimiter lines of open, example, sidebar and quote blocks (their prose is
 * translated), table delimiters and cell specs, list continuations, and the markers of titles, block titles, list
 * items, task boxes, callouts, admonition labels and description lists.
 *
 * The lines of a paragraph are one stretch, the line breaks being its gaps; a hard line break (` +` at the end) ends
 * the stretch and stays outside it. A table cell is a stretch per line; CSV and DSV tables are kept whole.
 *
 * Simplifications against Asciidoctor: a block attribute line is any line in square brackets; delimited blocks do
 * not nest (a verbatim block ends at its own delimiter, the compound ones are only marked by their lines); the
 * content of an `a|` cell is read as cell text.
 */
internal class AsciidocBlocks(
    private val text: String,
) {
    private val stretches = ArrayList<Stretch>()
    private var paragraph: Paragraph? = null
    private var verbatimEnd: String? = null
    private var tableEnd: String? = null
    private var literalParagraph = false
    private var verbatimNext = false
    private var attributeContinues = false
    private var afterDescription = false
    private var openerLine = false
    private var inHeader = false
    private var contentSeen = false
    private var contentSeenBefore = false
    private var prevBlank = true

    fun stretches(): List<Stretch> {
        var start = 0
        while (start < text.length) {
            val newline = text.indexOf('\n', start)
            val lineEnd = if (newline < 0) text.length else newline
            val end = if (lineEnd > start && text[lineEnd - 1] == '\r') lineEnd - 1 else lineEnd
            prevBlank = line(start, end)
            start = lineEnd + 1
        }
        flushParagraph()
        return stretches
    }

    /** Reads the line from [start] to [end]; true when it is blank or opens a block (an indented line after it is a literal). */
    private fun line(
        start: Int,
        end: Int,
    ): Boolean {
        val q = BlockSyntax.firstNonWs(text, start, end)
        val to = BlockSyntax.trimEnd(text, q, end)
        val blank = q >= end
        openerLine = false
        val verbatim = verbatimEnd
        val table = tableEnd
        when {
            verbatim != null -> {
                if (closes(q, to, verbatim)) {
                    verbatimEnd = null
                    openerLine = true
                }
            }

            literalParagraph -> {
                if (blank) {
                    literalParagraph = false
                } else if (table != null) {
                    if (closes(q, to, table)) {
                        literalParagraph = false
                        closeTable()
                    } else if (text[q] == '|' || isFence(q, to) || backtickFenceEnd(q, to) != null) {
                        literalParagraph = false
                        tableLine(q, to)
                    }
                } else if (start == q && (isFence(q, to) || backtickFenceEnd(q, to) != null)) {
                    literalParagraph = false
                    content(start, q, to)
                }
            }

            table != null -> {
                if (closes(q, to, table)) closeTable() else tableLine(q, to)
            }

            blank -> {
                flushParagraph()
                inHeader = false
                attributeContinues = false
            }

            attributeContinues -> {
                attributeContinues = text[to - 1] == '\\'
            }

            inHeader -> {}

            else -> {
                content(start, q, to)
            }
        }
        return blank || openerLine
    }

    private fun closeTable() {
        tableEnd = null
        verbatimNext = false
    }

    /** A line inside a table: verbatim blocks, comments, block attribute lines and macros stay out, the rest are cells. */
    private fun tableLine(
        q: Int,
        to: Int,
    ) {
        if (q >= to) return
        val first = text[q]
        val ticks = backtickFenceEnd(q, to)
        when {
            isFence(q, to) -> {
                verbatimNext = false
                verbatimEnd = text.substring(q, to)
            }

            ticks != null -> {
                verbatimNext = false
                verbatimEnd = text.substring(q, ticks)
            }

            first == '[' && text[to - 1] == ']' -> {
                if (isVerbatimStyle(q, to)) verbatimNext = true
            }

            text.startsWith("//", q) -> {}

            isBlockTitle(q, to) && (q until to).none { text[it] == '|' } -> {
                stretches += Stretch(q + 1 until to)
            }

            verbatimNext && first != '|' -> {
                verbatimNext = false
                literalParagraph = true
            }

            BLOCK_MACRO.matcher(text).region(q, to).matches() -> {}

            else -> {
                cells(q, to)
            }
        }
    }

    private fun closes(
        q: Int,
        to: Int,
        delimiter: String,
    ) = to - q == delimiter.length && text.startsWith(delimiter, q)

    /** A non-blank line outside any verbatim state. */
    private fun content(
        start: Int,
        q: Int,
        to: Int,
    ) {
        val first = text[q]
        if (start == q && delimiter(q, to)) return
        when {
            first == '[' && text[to - 1] == ']' -> {
                flushParagraph()
                if (isVerbatimStyle(q, to)) verbatimNext = true
                contentSeen = true
            }

            text.startsWith("//", q) -> {
                flushParagraph()
            }

            isAttributeEntry(q, to) -> {
                flushParagraph()
                attributeContinues = text[to - 1] == '\\'
            }

            verbatimNext && first != '.' && !isSectionTitle(q, to) -> {
                verbatimNext = false
                literalParagraph = true
            }

            start < q && prevBlank && !afterDescription && listMarkerEnd(q, to) == null -> {
                literalParagraph = true
            }

            else -> {
                prose(q, to)
            }
        }
    }

    /** A line that is a delimiter or a break and so is kept; opens verbatim blocks and tables. */
    private fun delimiter(
        q: Int,
        to: Int,
    ): Boolean {
        val length = to - q
        val c = text[q]
        val ticks = backtickFenceEnd(q, to)
        val kind =
            when {
                ticks != null -> 1
                isFence(q, to) -> 1
                length >= MIN_FENCE && c in "=*_" && sameChars(q, to, c) -> 2
                length == 2 && c == '-' && text[q + 1] == '-' -> 2
                length >= MIN_FENCE && c in "|,:" && sameChars(q + 1, to, '=') -> 3
                length == 3 && text.startsWith("<<<", q) -> 2
                length >= 3 && sameChars(q, to, '\'') -> 2
                else -> 0
            }
        if (kind == 0) return false
        flushParagraph()
        contentSeen = true
        verbatimNext = false
        openerLine = true
        val line = text.substring(q, to)
        if (kind == 1) {
            verbatimEnd = if (ticks != null) text.substring(q, ticks) else line
        } else if (kind == 3) {
            if (c == '|') tableEnd = line else verbatimEnd = line
        }
        return true
    }

    /** A `----`, `....`, `++++` or `////` line: it opens a block that ends at the same line. */
    private fun isFence(
        q: Int,
        to: Int,
    ) = to - q >= MIN_FENCE && text[q] in "-.+/" && sameChars(q, to, text[q])

    /** The end of the backticks of a fence line (exactly three, then maybe a language), or null when it is none. */
    private fun backtickFenceEnd(
        q: Int,
        to: Int,
    ): Int? {
        var k = q
        while (k < to && text[k] == '`') k++
        if (k - q != MIN_TICKS) return null
        for (i in k until to) if (text[i] == '`') return null
        return k
    }

    private fun sameChars(
        from: Int,
        to: Int,
        c: Char,
    ): Boolean {
        for (i in from until to) if (text[i] != c) return false
        return true
    }

    /** `[source,java]`, `[listing]`: the paragraph after it is code. */
    private fun isVerbatimStyle(
        q: Int,
        to: Int,
    ): Boolean {
        var j = q + 1
        while (j < to && text[j].isLetterOrDigit()) j++
        return text.substring(q + 1, j).lowercase() in VERBATIM_STYLES
    }

    /** `:name: value`, `:name!:` and `:!name:` lines. */
    private fun isAttributeEntry(
        q: Int,
        to: Int,
    ): Boolean {
        if (text[q] != ':') return false
        var j = q + 1
        if (j < to && text[j] == '!') j++
        val name = j
        while (j < to && (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == '-')) j++
        if (j == name) return false
        if (j < to && text[j] == '!') j++
        return j < to && text[j] == ':' && (j + 1 == to || text[j + 1] == ' ' || text[j + 1] == '\t')
    }

    private fun prose(
        q: Int,
        to: Int,
    ) {
        contentSeenBefore = contentSeen
        contentSeen = true
        afterDescription = false
        val first = text[q]
        when {
            first == '+' && to - q == 1 -> {
                flushParagraph()
                openerLine = true
            }

            BLOCK_MACRO.matcher(text).region(q, to).matches() -> {
                flushParagraph()
            }

            sectionTitle(q, to) -> {}

            isBlockTitle(q, to) -> {
                flushParagraph()
                openerLine = true
                stretches += Stretch(q + 1 until to)
            }

            else -> {
                proseAfterMarker(q, to)
            }
        }
    }

    /** A list item, an admonition or description list line, or a line of paragraph text. */
    private fun proseAfterMarker(
        q: Int,
        to: Int,
    ) {
        val marker = listMarkerEnd(q, to)
        val label = admonitionEnd(q, to)
        val term = descriptionTermEnd(q, to)
        when {
            marker != null -> {
                flushParagraph()
                textLine(marker, to)
            }

            label != null -> {
                flushParagraph()
                textLine(label, to)
            }

            term != null -> {
                describe(q, term, to)
            }

            else -> {
                textLine(q, to)
            }
        }
    }

    /** The index after the `=` marker of a section title line at [q], or -1 when it is none. */
    private fun titleMarkerEnd(
        q: Int,
        to: Int,
    ): Int {
        var h = q
        while (h < to && text[h] == '=') h++
        return if (h - q > MAX_TITLE || h >= to || (text[h] != ' ' && text[h] != '\t')) -1 else h
    }

    private fun isSectionTitle(
        q: Int,
        to: Int,
    ) = titleMarkerEnd(q, to) >= 0

    /** A block title `.Title` (not a `..` list marker, no blank after the dot). */
    private fun isBlockTitle(
        q: Int,
        to: Int,
    ) = text[q] == '.' && q + 1 < to && !text[q + 1].isWhitespace() && text[q + 1] != '.'

    /** A section title `== Text`: the marker stays; the first level-0 title opens the document header. */
    private fun sectionTitle(
        q: Int,
        to: Int,
    ): Boolean {
        val h = titleMarkerEnd(q, to)
        if (h < 0) return false
        val from = BlockSyntax.firstNonWs(text, h, to)
        flushParagraph()
        verbatimNext = false
        if (h - q == 1 && !contentSeenBefore) inHeader = true
        stretches += Stretch(from until to)
        return true
    }

    /** The index after a list marker (`*`, `-`, `.`, `1.`, `<1>`) and a task box at [q], or null. */
    private fun listMarkerEnd(
        q: Int,
        to: Int,
    ): Int? {
        val c = text[q]
        var j = q
        when {
            c == '*' || c == '.' -> {
                while (j < to && text[j] == c) j++
                if (j - q > MAX_LIST_LEVEL) return null
            }

            c == '-' -> {
                j++
            }

            c.isDigit() -> {
                while (j < to && text[j].isDigit()) j++
                if (j >= to || text[j] != '.') return null
                j++
            }

            c == '<' -> {
                j++
                while (j < to && (text[j].isDigit() || text[j] == '.')) j++
                if (j == q + 1 || j >= to || text[j] != '>') return null
                j++
            }

            else -> {
                return null
            }
        }
        if (j >= to || (text[j] != ' ' && text[j] != '\t')) return null
        val p = BlockSyntax.firstNonWs(text, j, to)
        if (p + 2 < to && text[p] == '[' && text[p + 1] in " x*" && text[p + 2] == ']' &&
            (p + 3 >= to || text[p + 3] == ' ' || text[p + 3] == '\t')
        ) {
            return BlockSyntax.firstNonWs(text, p + 3, to)
        }
        return p
    }

    /** The index after `NOTE: ` and the other admonition labels at [q], or null. */
    private fun admonitionEnd(
        q: Int,
        to: Int,
    ): Int? {
        for (label in ADMONITIONS) {
            val end = q + label.length
            if (end < to && text.startsWith(label, q) && (text[end] == ' ' || text[end] == '\t')) {
                return BlockSyntax.firstNonWs(text, end, to)
            }
        }
        return null
    }

    /** The index of the `::`, `:::`, `::::` or `;;` of a description list term at [q], or null. */
    private fun descriptionTermEnd(
        q: Int,
        to: Int,
    ): Int? {
        var i = q
        while (i < to) {
            val c = text[i]
            if (c != ':' && c != ';') {
                i++
                continue
            }
            var j = i
            while (j < to && text[j] == c) j++
            val run = j - i
            val limit = if (c == ':') MAX_DESCRIPTION_COLONS else 2
            if (i > q && run in 2..limit && (j == to || text[j] == ' ' || text[j] == '\t')) return i
            i = j
        }
        return null
    }

    /** A description list line: the term is a stretch, the `::` stays, the description starts a paragraph. */
    private fun describe(
        q: Int,
        marker: Int,
        to: Int,
    ) {
        flushParagraph()
        afterDescription = true
        stretches += Stretch(q until BlockSyntax.trimEnd(text, q, marker))
        var j = marker
        while (j < to && (text[j] == ':' || text[j] == ';')) j++
        textLine(BlockSyntax.firstNonWs(text, j, to), to)
    }

    /** A line of paragraph text from [from] to [to]; a hard break (` +`) ends the paragraph after it. */
    private fun textLine(
        from: Int,
        to: Int,
    ) {
        val hard = to - from >= 2 && text[to - 1] == '+' && (text[to - 2] == ' ' || text[to - 2] == '\t')
        val textTo = if (hard) BlockSyntax.trimEnd(text, from, to - 1) else to
        val open = paragraph
        if (open != null && !open.hardBreak) {
            open.gaps += open.to until from
            open.to = textTo
            open.hardBreak = hard
        } else {
            flushParagraph()
            paragraph = Paragraph(from, textTo, 0, from until textTo, hard)
        }
    }

    private fun flushParagraph() {
        paragraph?.let { stretches += it.stretch() }
        paragraph = null
    }

    /**
     * The cells of a table row from [q] to [to]: each trimmed cell is a stretch, the pipes, the padding and the cell
     * specs (`2+|`, `a|`, `.3+^|`) stay.
     */
    private fun cells(
        q: Int,
        to: Int,
    ) {
        var cell = q
        for (i in q..to) {
            if (i < to && (text[i] != '|' || (i > q && text[i - 1] == '\\'))) continue
            val first = BlockSyntax.firstNonWs(text, cell, i)
            var last = BlockSyntax.trimEnd(text, first, i)
            if (i < to && last == i) last = withoutSpec(first, last, cell == q || first > cell)
            if (first < last) stretches += Stretch(first until last)
            cell = i + 1
        }
    }

    /**
     * The end of the cell text from [first] to [last] without a cell spec at its end (it comes right before the next `|`). A
     * spec follows a blank, or starts the row or the cell after blanks ([atBoundary]).
     */
    private fun withoutSpec(
        first: Int,
        last: Int,
        atBoundary: Boolean,
    ): Int {
        var k = last
        while (k > first && !text[k - 1].isWhitespace()) k--
        if (k == first && !atBoundary) return last
        if (k == last || !CELL_SPEC.matcher(text).region(k, last).matches()) return last
        return BlockSyntax.trimEnd(text, first, k)
    }

    private companion object {
        const val MIN_FENCE = 4
        const val MIN_TICKS = 3
        const val MAX_TITLE = 6
        const val MAX_LIST_LEVEL = 5
        const val MAX_DESCRIPTION_COLONS = 4
        val ADMONITIONS = listOf("NOTE:", "TIP:", "IMPORTANT:", "WARNING:", "CAUTION:")
        val VERBATIM_STYLES =
            setOf(
                "source",
                "listing",
                "literal",
                "pass",
                "stem",
                "latexmath",
                "asciimath",
                "plantuml",
                "mermaid",
                "graphviz",
                "ditaa",
            )
        val BLOCK_MACRO: Pattern = Pattern.compile("[\\w-]+::[^\\s\\[]*\\[.*]")
        val CELL_SPEC: Pattern = Pattern.compile("(?:[0-9]{1,3}(?:\\.[0-9]{1,3})?[+*])?(?:\\.?[<^>]){0,2}[adehlms]?")
    }
}
