package dev.sluide.editors.asciidoc.editing

/**
 * A list line split into its [indent], [marker] (`*`..`*****`, `-`, `.`..`.....`, `12.`) with its [gap], and checkbox
 * ([box] `[ ]`, `[x]`, `[*]`) with its [boxGap]. A line without a marker has only the indent.
 */
internal class ListLine(
    val indent: String,
    val marker: String?,
    val gap: String,
    val box: String?,
    val boxGap: String,
) {
    val markerStart get() = indent.length
    val boxStart get() = indent.length + (marker?.length ?: 0) + gap.length
    val contentStart get() = boxStart + (box?.length ?: 0) + boxGap.length
    val isItem get() = marker != null
    val isBullet get() = marker != null && (marker[0] == '*' || marker == "-")
    val isNumbered get() = marker != null && (marker[0] == '.' || marker[0].isDigit())

    /** The nesting of the item: the length of a run of `*` or `.`, else 1. */
    val depth get() = if (marker != null && marker[0] in "*.") marker.length else 1
}

/**
 * Indent, marker (group 2, with a blank behind it; group 3, a lone `*`, `-` or `.` at the line's end: a longer run
 * such as `****` or `....` is a delimiter, no marker), gap, box and its gap.
 */
private val LIST =
    Regex(
        """^([ \t]*)(?:(?:(\*{1,5}|-|\.{1,5}|\d{1,9}\.)(?=[ \t])|([*.-])$)([ \t]*)""" +
            """(?:(\[[ x*]])(?=[ \t]|$)([ \t]*))?)?""",
    )

internal fun parseListLine(line: String): ListLine {
    val m = requireNotNull(LIST.matchAt(line, 0)) { "matches every line" }
    val g = m.groupValues
    return ListLine(g[1], (g[2] + g[3]).takeIf { it.isNotEmpty() }, g[4], g[5].takeIf { it.isNotEmpty() }, g[6])
}
