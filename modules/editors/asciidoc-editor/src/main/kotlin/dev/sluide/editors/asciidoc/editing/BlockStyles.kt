package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.DocLine
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.lineChange
import dev.sluide.editors.markupediting.lineEdits
import dev.sluide.editors.markupediting.splitLines
import dev.sluide.editors.markupediting.targetLines
import javafx.scene.control.IndexRange

/** The lines the block actions work on: the touched ones without the delimiter lines of blocks (`----`, `****`). */
private fun blockTargets(
    text: String,
    lines: List<DocLine>,
    selection: IndexRange,
) = targetLines(text, lines, selection).filter { !DELIMITER_LINE.matches(lines[it].of(text).trimEnd()) }

private val TITLE = Regex("^(={1,6}|#{1,6})[ \\t]+(.*)$")

/**
 * Makes every line the [selection] touches a title with [markers] equals signs, or a paragraph with 0 (ADR 0212):
 * 1 is the document title, 2 to 6 are section levels 1 to 5. A one-line title marker (`=`..`======`, or the
 * `#` form, followed by a blank) is replaced; a marker-less line gets one in front. When every line already has exactly
 * [markers] the lines become paragraphs. Blank lines are skipped unless the selection touches only one line (a caret
 * on an empty line gets `== `). Titles underlined on a second line are not converted. The selection stays on the same
 * text.
 */
internal fun setSection(
    text: String,
    selection: IndexRange,
    markers: Int,
): TextChange {
    require(markers in 0..6) { "Title markers out of range: $markers" }
    val lines = splitLines(text)
    val targets = blockTargets(text, lines, selection)
    val parts = targets.associateWith { TITLE.matchEntire(lines[it].of(text)) }
    val levelOf = parts.mapValues { (_, match) -> if (match == null) 0 else match.groupValues[1].length }
    val effective = if (levelOf.values.all { it == markers }) 0 else markers
    val marker = if (effective > 0) "=".repeat(effective) + " " else ""
    val newLines =
        parts.mapValues { (index, match) ->
            marker +
                if (match ==
                    null
                ) {
                    lines[index].of(text)
                } else {
                    match.groupValues[2]
                }
        }
    return lineChange(selection, lineEdits(text, lines, newLines))
}

internal enum class BlockStyle { BULLET, NUMBERED, CHECKLIST }

/**
 * A list line split into its [indent], [marker] (`*`..`*****`, `-`, `.`..`.....`, `12.`) with its [gap], and checkbox
 * ([box] `[ ]`, `[x]`, `[*]`) with its [boxGap]. A line without a marker has only the indent.
 */
private class ListLine(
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

private fun parseListLine(line: String): ListLine {
    val m = requireNotNull(LIST.matchAt(line, 0)) { "matches every line" }
    val g = m.groupValues
    return ListLine(g[1], (g[2] + g[3]).takeIf { it.isNotEmpty() }, g[4], g[5].takeIf { it.isNotEmpty() }, g[6])
}

private fun hasStyle(
    line: ListLine,
    style: BlockStyle,
): Boolean =
    when (style) {
        BlockStyle.BULLET -> line.isBullet && line.box == null
        BlockStyle.NUMBERED -> line.isNumbered && line.box == null
        BlockStyle.CHECKLIST -> line.box != null
    }

private fun markerFor(
    style: BlockStyle,
    depth: Int,
): String =
    when (style) {
        BlockStyle.BULLET -> "*".repeat(depth) + " "
        BlockStyle.NUMBERED -> ".".repeat(depth) + " "
        BlockStyle.CHECKLIST -> "*".repeat(depth) + " [ ] "
    }

/**
 * Toggles a list [style] on the non-blank lines the [selection] touches, or on the one touched line even when blank
 * (ADR 0212): bullet `* `, numbered `. `, checklist `* [ ] `. When all of them have the style it is removed (a
 * checklist item loses its whole marker); otherwise it is applied to the lines that lack it, replacing another list
 * marker (a converted checklist item loses its box) and keeping the nesting of a `*` or `.` marker. Indentation is
 * kept. The selection stays on the same text.
 */
internal fun toggleBlock(
    text: String,
    selection: IndexRange,
    style: BlockStyle,
): TextChange {
    val lines = splitLines(text)
    val targets = blockTargets(text, lines, selection)
    val parsed = targets.associateWith { parseListLine(lines[it].of(text)) }
    val remove = parsed.values.all { hasStyle(it, style) }
    val newLines =
        targets.associateWith { index ->
            val line = lines[index].of(text)
            val p = parsed.getValue(index)
            if (!remove && hasStyle(p, style)) {
                line
            } else {
                val marker = if (remove) "" else markerFor(style, p.depth)
                line.substring(0, p.markerStart) + marker + line.substring(p.contentStart)
            }
        }
    return lineChange(selection, lineEdits(text, lines, newLines))
}

/**
 * Toggles checklist boxes on the lines the [selection] touches (ADR 0212; the lines as in [toggleBlock]). A line with
 * a box gets it checked (`[x]`) or unchecked, a bullet item gets a box (`* [ ] `), a numbered item becomes a bullet
 * one with a box (Asciidoctor reads boxes only in unordered lists), a plain line becomes `* [ ] line`. `[ ]`, `[x]`
 * and `[*]` are boxes, `[X]` is not. Afterwards all lines are checklist items in one state: when no line had a box they are unchecked;
 * otherwise all become checked, except that they all become unchecked when every box was checked (`[*]` counts as
 * checked). The selection stays on the same text.
 */
internal fun toggleChecklist(
    text: String,
    selection: IndexRange,
): TextChange {
    val lines = splitLines(text)
    val targets = blockTargets(text, lines, selection)
    val parsed = targets.associateWith { parseListLine(lines[it].of(text)) }
    // Without an unchecked box (none at all, or all checked) every line becomes unchecked, else every line checked.
    val box = if (parsed.values.none { it.box == "[ ]" }) "[ ]" else "[x]"
    val newLines =
        targets.associateWith { index ->
            val line = lines[index].of(text)
            val p = parsed.getValue(index)
            when {
                p.isNumbered -> {
                    // Asciidoctor reads boxes only in unordered lists: a numbered item becomes a bullet one.
                    val bullet = "*".repeat(p.depth) + " " + box + " "
                    line.substring(0, p.markerStart) + bullet + line.substring(p.contentStart)
                }

                p.box != null -> {
                    line.substring(0, p.boxStart) + box + line.substring(p.boxStart + p.box.length)
                }

                p.isItem -> {
                    line.substring(0, p.contentStart) + (if (p.gap.isEmpty()) " " else "") + box + " " +
                        line.substring(p.contentStart)
                }

                else -> {
                    line.substring(0, p.contentStart) + "* " + box + " " + line.substring(p.contentStart)
                }
            }
        }
    return lineChange(selection, lineEdits(text, lines, newLines))
}
