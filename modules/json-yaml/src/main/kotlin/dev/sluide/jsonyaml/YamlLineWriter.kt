package dev.sluide.jsonyaml

/** Writes the lines of a [YamlLinePlan] into a [FormatBuilder]: the new indentation, the edited line, the line break. */
internal class YamlLineWriter(
    private val text: String,
    private val plan: YamlLinePlan,
    private val builder: FormatBuilder,
) {
    private val lines = plan.lines
    private var edit = 0

    /**
     * Writes lines `[first, last]` with their own line breaks between them: blank lines come as one (none at the start
     * or the end), and the last line keeps its break when [lastBreak] is true.
     */
    fun write(
        first: Int,
        last: Int,
        lastBreak: Boolean,
    ) {
        if (first == 0 && lines.indentStart(0) > 0) builder.append(text, 0, lines.indentStart(0))
        var written = false
        var pendingBreak = ""
        var blankBreak: String? = null
        for (line in first..last) {
            if (lines.isBlank(line) && !plan.keepBlank[line]) {
                if (written && blankBreak == null) blankBreak = lines.terminator(line)
                continue
            }
            if (written) {
                builder.append(pendingBreak)
                blankBreak?.let(builder::append)
            }
            blankBreak = null
            writeLine(line)
            pendingBreak = lines.terminator(line)
            written = true
        }
        if (lastBreak) builder.append(pendingBreak)
    }

    private fun writeLine(line: Int) {
        val start = lines.indentStart(line)
        val end = lines.end(line)
        when (plan.mode[line]) {
            YamlLinePlan.VERBATIM -> {
                builder.append(text, start, end)
            }

            YamlLinePlan.BLANK_SHIFT -> {
                // spaces shift; a tab or other whitespace after them is content and stays
                val spaces = lines.indent(line)
                val rest = start + spaces
                if (end > start) {
                    builder.appendRepeated(" ", maxOf(0, spaces + plan.delta[line]))
                    builder.append(text, rest, end)
                }
            }

            YamlLinePlan.SHIFT -> {
                builder.appendRepeated(" ", plan.lead[line])
                builder.append(text, start + lines.indent(line), if (plan.keepEol[line]) end else trimmed(start, end))
            }

            else -> {
                writeNormal(line, trimmedIf(line, lines.firstContent(line), end))
            }
        }
    }

    private fun trimmedIf(
        line: Int,
        from: Int,
        end: Int,
    ) = if (plan.keepEol[line]) end else trimmed(from, end)

    /** [end] moved back over trailing spaces and tabs, not before [from]. */
    private fun trimmed(
        from: Int,
        end: Int,
    ): Int {
        var e = end
        while (e > from && (text[e - 1] == ' ' || text[e - 1] == '\t')) e--
        return e
    }

    private fun writeNormal(
        line: Int,
        end: Int,
    ) {
        val from = lines.firstContent(line)
        builder.appendRepeated(" ", plan.lead[line])
        val edits = plan.edits
        var pos = from
        while (edit < edits.size && edits.start(edit) < end) {
            if (edits.start(edit) >= pos) {
                builder.append(text, pos, edits.start(edit))
                builder.append(edits.text(edit))
                pos = edits.end(edit)
            }
            edit++
        }
        builder.append(text, pos, end)
    }
}
