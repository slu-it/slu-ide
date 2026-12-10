package dev.sluide.editors.asciidoc.highlight

/** The language of the next block or paragraph, from its block attribute line; `null` if it names none. */
internal class Source(
    val language: String?,
)

/** The questions about lines and their syntax that [AsciidocHighlighter] asks of its [text], without state. */
internal class AsciidocLines(
    private val text: String,
) {
    /**
     * The end of the list marker at [at] (`*`, `-`, `.`, `1.`, `a.`, `iv)`, with a checklist box) of a line that
     * ends at [end], when a blank follows it; `-1` if the line starts no list item.
     */
    fun listMarkerEnd(
        at: Int,
        end: Int,
    ): Int {
        val c = text[at]
        if (c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z') return orderedMarkerEnd(at, end)
        var after = at + 1
        while (after < end && text[after] == c) after++
        val length = after - at
        val spaced = after < end && (text[after] == ' ' || text[after] == '\t')
        val valid = spaced && (((c == '*' || c == '.') && length <= 5) || (c == '-' && length == 1))
        if (!valid) return -1
        if (c == '.') return after
        var box = after
        while (box < end && (text[box] == ' ' || text[box] == '\t')) box++
        val checkbox =
            box + 3 <= end && text[box] == '[' && text[box + 1] in " x*" && text[box + 2] == ']' &&
                (box + 3 == end || text[box + 3] == ' ' || text[box + 3] == '\t')
        return if (checkbox) box + 3 else after
    }

    /**
     * The end of an ordered marker at [at] followed by a blank, as Asciidoctor's: digits and a dot (`10.`), one letter
     * and a dot (`a.`), or Roman numeral letters and a parenthesis (`iv)`); `-1` if there is none.
     */
    fun orderedMarkerEnd(
        at: Int,
        end: Int,
    ): Int {
        var j = at
        val closing: Char
        if (text[at] in '0'..'9') {
            while (j < end && text[j] in '0'..'9') j++
            closing = '.'
        } else if (at + 1 < end && text[at + 1] == '.') {
            j = at + 1
            closing = '.'
        } else {
            while (j < end && text[j] in ROMAN_LETTERS) j++
            closing = ')'
        }
        if (j >= end - 1 || text[j] != closing) return -1
        return if (text[j + 1] == ' ' || text[j + 1] == '\t') j + 1 else -1
    }

    /** The `::`, `:::`, `::::` or `;;` of a description list item from [from] to [end]; `null` if there is none. */
    fun descriptionMarker(
        from: Int,
        end: Int,
    ): IntRange? {
        var j = from
        while (j < end - 1) {
            val c = text[j]
            if ((c == ':' || c == ';') && text[j + 1] == c) {
                var k = j + 2
                while (k < end && text[k] == c) k++
                val spaced = k == end || text[k] == ' ' || text[k] == '\t'
                if (j > from && spaced && k - j <= (if (c == ':') 4 else 2)) return j until k
                j = k
            } else {
                j++
            }
        }
        return null
    }

    /** Whether [start] to [end] is a preprocessor directive (`ifdef::`, `include::` and the like) with its bracket. */
    fun isDirective(
        start: Int,
        end: Int,
    ) = text[end - 1] == ']' && DIRECTIVES.any { text.startsWith(it, start) }

    fun isSectionTitle(
        start: Int,
        end: Int,
    ): Boolean {
        var marker = start
        while (marker < end && text[marker] == text[start]) marker++
        return marker - start <= 6 && marker + 1 < end && (text[marker] == ' ' || text[marker] == '\t')
    }

    /** Whether the line [start] to [end] may be the text of an underlined title: no `.` first, a letter or digit in it. */
    fun isTitleText(
        start: Int,
        end: Int,
    ) = text[start] != '.' && (start until end).any { text[it].isLetterOrDigit() }

    /**
     * The level (0 to 4 for `=`, `-`, `~`, `^`, `+`) of the title [start] to [end] when the line [underlineStart] to
     * [underlineEnd] underlines it: one of those characters repeated, its length in characters less than two off the
     * title's; `-1` if it does not. The same rule as `AsciidocOutline.underlineLevel` in the preview package (which
     * counts levels from 1), Asciidoctor's `setext_section_title?`; the two are separate because the outline reads
     * lines and this reads offsets.
     */
    fun underlineLevel(
        start: Int,
        end: Int,
        underlineStart: Int,
        underlineEnd: Int,
    ): Int {
        if (underlineEnd <= underlineStart) return -1
        val level = UNDERLINES.indexOf(text[underlineStart])
        if (level < 0 || !isRun(underlineStart, underlineEnd, text[underlineStart])) return -1
        val difference = text.codePointCount(start, end) - (underlineEnd - underlineStart)
        return if (difference in -1..1) level else -1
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

    /** The end of the blanks from [start] on, at most to [end]. */
    fun indentEnd(
        start: Int,
        end: Int,
    ): Int {
        var at = start
        while (at < end && (text[at] == ' ' || text[at] == '\t')) at++
        return at
    }

    /** The start of the line after the one that ends at [lineEnd]; the end of the text after the last line. */
    fun nextLine(lineEnd: Int): Int = minOf(lineEnd + 1, text.length)

    fun lineEnd(from: Int): Int = text.indexOf('\n', from).let { if (it < 0) text.length else it }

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

    /** The end of the line from [start] to [newline] without trailing blanks and carriage return. */
    fun trimmedLineEnd(
        start: Int,
        newline: Int,
    ): Int {
        var end = newline
        while (end > start && (text[end - 1] == '\r' || text[end - 1] == ' ' || text[end - 1] == '\t')) end--
        return end
    }

    companion object {
        const val ROMAN_LETTERS = "IVXivx"
        const val UNDERLINES = "=-~^+"
        val DIRECTIVES = listOf("ifdef::", "ifndef::", "ifeval::", "endif::", "include::")
        val ADMONITIONS = listOf("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION")
    }
}
