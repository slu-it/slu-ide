package dev.sluide.editors.markupediting

import dev.sluide.editors.core.OffsetEdit
import javafx.scene.control.IndexRange

/** One line of the document: `[start, end)` without its `\n`. */
class DocLine(
    val start: Int,
    val end: Int,
) {
    fun of(text: String): String = text.substring(start, end)
}

/** Splits [text] at `\n`; an empty text and a text ending in `\n` each have a last, empty line. */
fun splitLines(text: String): List<DocLine> {
    val result = ArrayList<DocLine>()
    var start = 0
    while (true) {
        val newline = text.indexOf('\n', start)
        if (newline < 0) {
            result.add(DocLine(start, text.length))
            return result
        }
        result.add(DocLine(start, newline))
        start = newline + 1
    }
}

/** The index of the line holding [offset]; an offset at a `\n` belongs to the line that the `\n` ends. */
fun lineIndexAt(
    lines: List<DocLine>,
    offset: Int,
): Int = lines.indexOfLast { it.start <= offset }

/**
 * The lines a selection touches. A non-empty selection that ends at the very start of a line does not touch that
 * line (selecting two whole lines with the mouse or Shift+Down ends there).
 */
fun touchedLines(
    lines: List<DocLine>,
    selection: IndexRange,
): IntRange {
    val first = lineIndexAt(lines, selection.start)
    var last = lineIndexAt(lines, selection.end)
    if (selection.end > selection.start && lines[last].start == selection.end) last--
    return first..last
}

/**
 * The lines a block action changes: the touched lines without the blank ones, except that a single touched line is
 * kept even when blank (a caret on an empty line starts a list or heading there).
 */
fun targetLines(
    text: String,
    lines: List<DocLine>,
    selection: IndexRange,
): List<Int> {
    val touched = touchedLines(lines, selection).toList()
    if (touched.size == 1) return touched
    return touched.filter { !lines[it].of(text).isBlank() }
}

/**
 * Where [offset] ends up after [edits] (ascending, not overlapping). A pure insertion at the offset pushes it behind
 * the inserted text only with [afterInsert]; an offset at the start of a deletion or replacement stays; an offset
 * inside one moves to the end of the replacement text.
 */
fun mapOffset(
    offset: Int,
    edits: List<OffsetEdit>,
    afterInsert: Boolean,
): Int {
    var delta = 0
    for (edit in edits) {
        val growth = edit.text.length - (edit.end - edit.start)
        when {
            edit.end < offset || (edit.end == offset && edit.start < edit.end) -> delta += growth
            edit.end == offset -> return offset + delta + if (afterInsert) growth else 0
            edit.start < offset -> return edit.start + delta + edit.text.length
            else -> return offset + delta
        }
    }
    return offset + delta
}

/**
 * The smallest edits that turn the lines of [newLines] (index to new text) into their new text: the common end of old
 * and new line is kept first, then the common start, so that an insertion at a line's start stays at its start.
 */
fun lineEdits(
    text: String,
    lines: List<DocLine>,
    newLines: Map<Int, String>,
): List<OffsetEdit> =
    newLines.keys.sorted().mapNotNull { index ->
        val line = lines[index]
        val old = line.of(text)
        val new = newLines.getValue(index)
        if (old == new) return@mapNotNull null
        val limit = minOf(old.length, new.length)
        var suffix = 0
        while (suffix < limit && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix++
        var prefix = 0
        while (prefix < limit - suffix && old[prefix] == new[prefix]) prefix++
        OffsetEdit(line.start + prefix, line.end - suffix, new.substring(prefix, new.length - suffix))
    }

/** The change of a line action: [edits] and the selection mapped through them, both ends behind insertions. */
fun lineChange(
    selection: IndexRange,
    edits: List<OffsetEdit>,
): TextChange =
    TextChange(
        edits,
        IndexRange(
            mapOffset(selection.start, edits, afterInsert = true),
            mapOffset(selection.end, edits, afterInsert = true),
        ),
    )

/** The columns [whitespace] spans, a tab counting [tabWidth]. */
fun columns(
    whitespace: String,
    tabWidth: Int,
): Int = whitespace.sumOf { if (it == '\t') tabWidth else 1 }
