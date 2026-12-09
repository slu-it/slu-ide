package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.lineIndexAt
import dev.sluide.editors.markupediting.mapOffset
import dev.sluide.editors.markupediting.splitLines
import javafx.scene.control.IndexRange

internal enum class InlineStyle(
    val marker: String,
) {
    BOLD("**"),
    ITALIC("*"),
    STRIKETHROUGH("~~"),
    CODE("`"),
}

/**
 * Toggles an inline [style] on [selection] (ADR 0206).
 *
 * - A selection is wrapped in the marker, or unwrapped when the markers sit just outside it or it starts and ends
 *   with them. Whitespace at the selection's ends stays outside the markers; afterwards the selection covers the
 *   text without the whitespace and the markers. A selection of only whitespace gets an empty marker pair behind it.
 * - Over several lines each line is wrapped on its own: blank lines are skipped, and a line's indent and list, task,
 *   quote or heading marker stay outside. When every line is wrapped they are unwrapped; when some are, only the
 *   others get markers; when none is but the whole selection is, the markers around the whole selection go.
 * - Without a selection the word at the caret is used (letters, digits, `_` and `'`, by code point; an emoji is no
 *   word) and the caret stays in it. Without a word the marker pair is inserted with the caret between. A caret in
 *   an empty pair removes it.
 * - ITALIC counts a run of `*` as italic only when its length is odd, so `**bold**` is not italic but `***x***` is;
 *   BOLD needs a run of at least two. Removing takes one (italic) or two (bold) stars off each side.
 * - CODE follows the CommonMark code span rule: a run of backticks one longer than the longest run inside, with a
 *   space inside each end when the text starts or ends with a backtick; unwrapping takes that space off again.
 */
internal fun toggleInline(
    text: String,
    selection: IndexRange,
    style: InlineStyle,
): TextChange {
    if (selection.start == selection.end) return toggleAtCaret(text, selection.start, style)
    val segments = segments(text, selection.start, selection.end)
    if (segments.isEmpty()) return insertPair(selection.end, style)
    return toggleSegments(text, segments, style)
}

private fun insertPair(
    at: Int,
    style: InlineStyle,
): TextChange {
    val marker = style.marker
    return TextChange(listOf(OffsetEdit(at, at, marker + marker)), IndexRange(at + marker.length, at + marker.length))
}

private fun isWordCodePoint(cp: Int): Boolean = Character.isLetterOrDigit(cp) || cp == '_'.code || cp == '\''.code

private fun toggleAtCaret(
    text: String,
    caret: Int,
    style: InlineStyle,
): TextChange {
    var wordStart = caret
    while (wordStart > 0 && isWordCodePoint(text.codePointBefore(wordStart))) {
        wordStart -= Character.charCount(text.codePointBefore(wordStart))
    }
    var wordEnd = caret
    while (wordEnd < text.length && isWordCodePoint(text.codePointAt(wordEnd))) {
        wordEnd += Character.charCount(text.codePointAt(wordEnd))
    }
    while (wordStart < wordEnd && text[wordStart] in "'_") wordStart++
    while (wordEnd > wordStart && text[wordEnd - 1] in "'_") wordEnd--
    val unwrap = unwrapEdits(text, wordStart, wordEnd, style)
    if (unwrap != null) {
        val moved = mapOffset(caret, unwrap, afterInsert = true)
        return TextChange(unwrap, IndexRange(moved, moved))
    }
    if (wordStart == wordEnd) return insertPair(caret, style)
    val wrap = wrapEdits(text, wordStart, wordEnd, style)
    val moved =
        caret + (if (caret >= wordStart) wrap.first().text.length else 0) +
            (if (caret > wordEnd) wrap.last().text.length else 0)
    return TextChange(wrap, IndexRange(moved, moved))
}

private fun toggleSegments(
    text: String,
    segments: List<IntRange>,
    style: InlineStyle,
): TextChange {
    val start = segments.first().first
    val end = segments.last().last + 1
    val unwraps = segments.map { unwrapEdits(text, it.first, it.last + 1, style) }
    val whole = if (unwraps.all { it == null }) unwrapEdits(text, start, end, style) else null
    val edits =
        when {
            unwraps.none { it == null } -> unwraps.filterNotNull().flatten()
            whole != null -> whole
            else -> segments.indices.flatMap { wrapOrKeep(text, segments[it], unwraps[it], style) }
        }
    return TextChange(
        edits,
        IndexRange(mapOffset(start, edits, afterInsert = true), mapOffset(end, edits, afterInsert = false)),
    )
}

private fun wrapOrKeep(
    text: String,
    segment: IntRange,
    unwrap: List<OffsetEdit>?,
    style: InlineStyle,
): List<OffsetEdit> = if (unwrap != null) emptyList() else wrapEdits(text, segment.first, segment.last + 1, style)

private val HEADING_MARKER = Regex("^#{1,6}[ \\t]+")

/** The trimmed, non-blank parts of the lines in `[start, end)` behind each line's indent and block markers. */
private fun segments(
    text: String,
    start: Int,
    end: Int,
): List<IntRange> {
    val lines = splitLines(text)
    val result = ArrayList<IntRange>()
    for (index in lineIndexAt(lines, start)..lineIndexAt(lines, end - 1)) {
        val line = lines[index]
        val content = line.of(text).let { it.substring(parseLine(it).contentStart) }
        val contentStart = line.end - content.length
        val heading = HEADING_MARKER.find(content)
        val from = maxOf(start, contentStart + if (heading == null) 0 else heading.value.length)
        val to = minOf(line.end, end)
        if (from >= to) continue
        val part = text.substring(from, to)
        if (part.isBlank()) continue
        result.add(from + (part.length - part.trimStart().length) until to - (part.length - part.trimEnd().length))
    }
    return result
}

private fun runBefore(
    text: String,
    at: Int,
    char: Char,
    floor: Int = 0,
): Int {
    var n = 0
    while (at - n - 1 >= floor && text[at - n - 1] == char) n++
    return n
}

private fun runAfter(
    text: String,
    at: Int,
    char: Char,
    limit: Int = text.length,
): Int {
    var n = 0
    while (at + n < limit && text[at + n] == char) n++
    return n
}

private fun deletions(vararg ranges: IntRange): List<OffsetEdit> = ranges.map { OffsetEdit(it.first, it.last + 1, "") }

/**
 * The deletions that remove the [style] markers around `[start, end)` or at its ends, or null when it is not wrapped.
 */
private fun unwrapEdits(
    text: String,
    start: Int,
    end: Int,
    style: InlineStyle,
): List<OffsetEdit>? =
    if (style == InlineStyle.CODE) unwrapCode(text, start, end) else unwrapMarker(text, start, end, style)

private fun unwrapMarker(
    text: String,
    start: Int,
    end: Int,
    style: InlineStyle,
): List<OffsetEdit>? {
    val marker = style.marker
    val n = marker.length
    val char = marker[0]

    // BOLD: a run of two or more; ITALIC: an odd run; STRIKETHROUGH: the exact marker.
    fun counts(run: Int) =
        when (style) {
            InlineStyle.ITALIC -> run % 2 == 1
            else -> run >= 2
        }
    if (counts(runBefore(text, start, char)) && counts(runAfter(text, end, char))) {
        return deletions(start - n until start, end until end + n)
    }
    val lead = runAfter(text, start, char, end)
    val trail = runBefore(text, end, char, start)
    if (end - start >= 2 * n && counts(lead) && counts(trail)) {
        return deletions(start until start + n, end - n until end)
    }
    return null
}

private fun unwrapCode(
    text: String,
    start: Int,
    end: Int,
): List<OffsetEdit>? {
    val outside = runBefore(text, start, '`')
    if (outside > 0 && outside == runAfter(text, end, '`')) {
        return deletions(start - outside until start, end until end + outside)
    }
    val run = runAfter(text, start, '`', end)
    if (run == 0 || run != runBefore(text, end, '`', start) || end - start < 2 * run) return null
    val inner = text.substring(start + run, end - run)
    val padded = inner.startsWith(" ") && inner.endsWith(" ") && inner.isNotBlank()
    val pad = if (padded) 1 else 0
    return deletions(start until start + run + pad, end - run - pad until end)
}

private fun wrapEdits(
    text: String,
    start: Int,
    end: Int,
    style: InlineStyle,
): List<OffsetEdit> {
    var open = style.marker
    var close = style.marker
    if (style == InlineStyle.CODE) {
        val content = text.substring(start, end)
        val fence = "`".repeat(longestBacktickRun(content) + 1)
        val pad = if (content.startsWith("`") || content.endsWith("`")) " " else ""
        open = fence + pad
        close = pad + fence
    }
    return listOf(OffsetEdit(start, start, open), OffsetEdit(end, end, close))
}

/** The length of the longest run of backticks in [text], 0 without one. */
internal fun longestBacktickRun(text: String): Int =
    Regex("`+").findAll(text).fold(0) { longest, run -> maxOf(longest, run.value.length) }
