package dev.sluide.jsonyaml

/** What YAML Sort Keys reads off the text around SnakeYAML's marks: indicators, comments and line ends. */
internal object YamlSortText {
    /**
     * A block scalar's end mark lies behind its trailing blank lines; the content ends on the last non-blank line, with
     * that line's own trailing spaces. Other scalars and the empty range have no blanks at their end and stay as they are.
     */
    fun trimTrailingBlanks(
        text: String,
        start: Int,
        end: Int,
    ): Int {
        var q = end
        while (q > start && text[q - 1].isWhitespace()) q--
        while (q < end && text[q] != '\n' && text[q] != '\r') q++
        return q
    }

    /** Whether the block scalar header at [start] (after any anchor or tag) has the keep indicator `+`. */
    fun keepsBlankLines(
        text: String,
        start: Int,
    ): Boolean {
        var p = start
        while (p < text.length && text[p] != '|' && text[p] != '>' && text[p] != '\n' && text[p] != '\r') p++
        while (p < text.length && !text[p].isWhitespace()) {
            if (text[p] == '+') return true
            p++
        }
        return false
    }

    /**
     * The end of a keep-chomped block scalar whose trimmed end is [trimmed] and whose end mark is [end]: its trailing
     * blank lines belong to its value, so they stay in its slice, but not the last line break, which separates it from
     * the next member as it separates any other member.
     */
    fun keepBlankLinesEnd(
        text: String,
        trimmed: Int,
        end: Int,
    ): Int {
        var e = end
        if (e > trimmed && text[e - 1] == '\n') e--
        if (e > trimmed && text[e - 1] == '\r') e--
        return e
    }

    /** The index of the `?` of an explicit key whose key node starts at [keyStart], else [keyStart]. */
    fun explicitStart(
        text: String,
        keyStart: Int,
    ): Int {
        var p = keyStart - 1
        while (p >= 0 && text[p].isWhitespace()) p--
        if (p < 0 || p + 1 >= keyStart || text[p] != '?') return keyStart
        var before = p - 1
        while (before >= 0 && (text[before] == ' ' || text[before] == '\t')) before--
        val flowStart = before >= 0 && (text[before] == '{' || text[before] == ',')
        return if (flowStart || onlyDashesBefore(text, p)) p else keyStart
    }

    /** Whether only blanks and block sequence dashes stand before [p] on its line. */
    private fun onlyDashesBefore(
        text: String,
        p: Int,
    ): Boolean {
        var i = p - 1
        while (i >= 0 && text[i] != '\n' && text[i] != '\r') {
            if (text[i] != ' ' && text[i] != '\t' && text[i] != '-') return false
            i--
        }
        return true
    }

    /**
     * The start of the own-line comments directly above the key at [keyStart] (no blank line between) and at its
     * column, else it.
     */
    fun attachedAbove(
        text: String,
        keyStart: Int,
    ): Int {
        var lineStart = text.lastIndexOf('\n', keyStart - 1) + 1
        val lineStartOfKey = lineStart
        for (i in lineStart until keyStart) if (text[i] != ' ' && text[i] != '\t') return keyStart
        var attach = keyStart
        while (lineStart > 0) {
            val previousEnd = lineStart - 1
            val previousStart = text.lastIndexOf('\n', previousEnd - 1) + 1
            var q = previousStart
            while (q < previousEnd && (text[q] == ' ' || text[q] == '\t')) q++
            if (q >= previousEnd || text[q] != '#' || q - previousStart != keyStart - lineStartOfKey) break
            attach = q
            lineStart = previousStart
        }
        return attach
    }

    /** The end of the line that holds [from], at most [to]. */
    fun lineEnd(
        text: String,
        from: Int,
        to: Int,
    ): Int {
        var p = from
        while (p < to && text[p] != '\n' && text[p] != '\r') p++
        return p
    }

    /** The comments and commas in the gap `text[from, to)` between members; anything else ends the list. */
    fun gapTokens(
        text: String,
        from: Int,
        to: Int,
        into: GapTokens,
    ) {
        into.clear()
        var p = from
        while (p < to) {
            val c = text[p]
            when {
                c == ',' -> {
                    into.add(p, p + 1, GapTokens.COMMA)
                    p++
                }

                c == '#' -> {
                    val end = lineEnd(text, p, to)
                    into.add(p, end, GapTokens.LINE)
                    p = end
                }

                c.isWhitespace() -> {
                    p++
                }

                else -> {
                    return
                }
            }
        }
    }
}
