package dev.sluide.jsonyaml

/** Writes the lines of a [YamlLinePlan] into a [FormatBuilder]: the new indentation, the edited line, the line break. */
internal class YamlLineWriter(
    private val text: String,
    private val plan: YamlLinePlan,
    private val builder: FormatBuilder,
) {
    private val lines = plan.lines
    private var edit = 0

    /** Writes lines `[first, last]`, each followed by its own line break except the last one when [lastBreak] is false. */
    fun write(
        first: Int,
        last: Int,
        lastBreak: Boolean,
    ) {
        for (line in first..last) {
            writeLine(line)
            if (line < last || lastBreak) builder.append(lines.terminator(line))
        }
    }

    private fun writeLine(line: Int) {
        if (line == 0 && lines.indentStart(0) > 0) builder.append(text, 0, lines.indentStart(0))
        val from = lines.firstContent(line)
        val end = lines.end(line)
        if (from == end) return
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
