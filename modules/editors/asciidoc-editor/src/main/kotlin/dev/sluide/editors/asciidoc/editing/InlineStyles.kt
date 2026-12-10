package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.lineIndexAt
import dev.sluide.editors.markupediting.mapOffset
import dev.sluide.editors.markupediting.splitLines
import javafx.scene.control.IndexRange

/** The text that opens and closes an inline mark. */
internal class Mark(
    val open: String,
    val close: String,
)

/**
 * The inline marks of AsciiDoc: each has a constrained form (one character, for text between non-word characters) and
 * an unconstrained, doubled one (for text inside a word). Strikethrough is a role on the `#` mark.
 */
internal enum class InlineStyle(
    private val constrained: Mark,
    private val unconstrained: Mark,
    /** Besides word characters, the characters a single mark cannot open after (Asciidoctor's `QUOTE_SUBS`). */
    private val noOpenAfter: String,
    /** Besides word characters, the characters a single mark cannot close before. */
    private val noCloseBefore: String,
) {
    BOLD(Mark("*", "*"), Mark("**", "**"), ";:}", ""),
    ITALIC(Mark("_", "_"), Mark("__", "__"), ";:}", ""),
    MONOSPACE(Mark("`", "`"), Mark("``", "``"), ";:\"'`}", "\"'`"),
    STRIKETHROUGH(Mark("[.line-through]#", "#"), Mark("[.line-through]##", "##"), "&;:}", ""),
    ;

    /** The doubled form first: it must be taken off before the single one, or it would be read as the single. */
    internal val forms get() = listOf(unconstrained, constrained)

    internal fun form(doubled: Boolean) = if (doubled) unconstrained else constrained

    /** Whether a single mark between [before] and [after] (null at a line's end) is read as a mark. */
    internal fun readsSingle(
        before: Char?,
        after: Char?,
    ) = (before == null || (!isWord(before) && before !in noOpenAfter)) &&
        (after == null || (!isWord(after) && after !in noCloseBefore))
}

/**
 * Toggles an inline [style] on [selection] (ADR 0212).
 *
 * - The text to mark gets the single mark when Asciidoctor reads it as one there ([InlineStyle.readsSingle]: no word
 *   character touches it, and the character before is none of the mark's own, `:;}` and more: `"'`` for monospace,
 *   `&` for the strikethrough), and the doubled one otherwise, so that what is written is read as the mark. A
 *   selection already marked (the marks just outside it or at its ends) loses them; a single mark only counts as
 *   marked where Asciidoctor would read it as one.
 * - Whitespace at the selection's ends stays outside the marks. Over several lines each line is marked on its own:
 *   blank lines are skipped, and a section marker and a list marker with its checkbox stay outside. When every line is
 *   marked they are unmarked; when some are, only the others get marks; when none is but the whole selection is, the
 *   marks around it go.
 * - Without a selection the word at the caret is used (letters, digits, `_` and `'`) and the caret stays in it.
 *   Without a word an empty pair is inserted with the caret between; a caret in an empty pair removes it. A caret on
 *   a delimiter line or inside a verbatim block (listing, literal, passthrough, comment) changes nothing.
 */
internal fun toggleInline(
    text: String,
    selection: IndexRange,
    style: InlineStyle,
): TextChange {
    if (selection.start == selection.end) return toggleAtCaret(text, selection.start, style)
    val segments = segments(text, selection.start, selection.end)
    if (segments.isEmpty()) {
        // Only blanks selected: an empty pair. Else only markers, delimiter lines and verbatim lines: nothing to mark.
        val blank = text.substring(selection.start, selection.end).isBlank()
        return if (blank) insertPair(text, selection.end, style) else TextChange(emptyList(), selection)
    }
    return toggleSegments(text, segments, style)
}

private fun isWord(c: Char) = c.isLetterOrDigit() || c == '_'

private fun charBefore(
    text: String,
    at: Int,
): Char? = if (at == 0) null else text[at - 1]

private fun charAt(
    text: String,
    at: Int,
): Char? = if (at >= text.length) null else text[at]

/** The form [style] has around `[start, end)`: doubled where a constrained mark would not be read as one. */
private fun markAround(
    text: String,
    start: Int,
    end: Int,
    style: InlineStyle,
): Mark = style.form(!style.readsSingle(charBefore(text, start), charAt(text, end)))

private fun insertPair(
    text: String,
    at: Int,
    style: InlineStyle,
): TextChange {
    val mark = markAround(text, at, at, style)
    val caret = at + mark.open.length
    return TextChange(listOf(OffsetEdit(at, at, mark.open + mark.close)), IndexRange(caret, caret))
}

private fun isWordCodePoint(cp: Int): Boolean = Character.isLetterOrDigit(cp) || cp == '_'.code || cp == '\''.code

private fun toggleAtCaret(
    text: String,
    caret: Int,
    style: InlineStyle,
): TextChange {
    // On a delimiter line or in a verbatim block a mark is literal text, and changing one breaks the block or the code.
    val blocked = lineIndexAt(splitLines(text), caret) in blockLineIndexes(text)
    if (blocked) return TextChange(emptyList(), IndexRange(caret, caret))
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
    if (wordStart == wordEnd) return insertPair(text, caret, style)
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

/** A section title marker, or a list marker (bullet, numbered) with its checkbox: what stays outside the marks. */
private val LINE_MARKER =
    Regex("""^(?:(?:={1,6}|#{1,6})[ \t]+|[ \t]*(?:(?:\*{1,5}|-|\.{1,5}|\d{1,9}\.)[ \t]+(?:\[[ x*]][ \t]+)?)?)""")

/** A delimiter line of a block (`----`, `====`, `--`, `|===`, ...): marks do not go on it. */
internal val DELIMITER_LINE = Regex("""^(?:([-=*_.+/])\1{3,}|--|[|,:!]={3,})[ \t]*$""")

/** The delimiters of the blocks whose lines are verbatim: no inline marks go inside. */
private const val VERBATIM_DELIMITERS = "-.+/"

/** The indexes of the lines that are delimiter lines or lie inside a verbatim block. */
internal fun blockLineIndexes(text: String): Set<Int> {
    val result = HashSet<Int>()
    var open: String? = null
    splitLines(text).forEachIndexed { index, line ->
        val content = line.of(text).trimEnd()
        when {
            open != null -> {
                result.add(index)
                if (content == open) open = null
            }

            DELIMITER_LINE.matches(content) -> {
                result.add(index)
                if (content[0] in VERBATIM_DELIMITERS && content.length >= 4) open = content
            }
        }
    }
    return result
}

/** The trimmed, non-blank parts of the lines in `[start, end)` behind each line's markers. */
private fun segments(
    text: String,
    start: Int,
    end: Int,
): List<IntRange> {
    val lines = splitLines(text)
    val result = ArrayList<IntRange>()
    val blocks = blockLineIndexes(text)
    for (index in lineIndexAt(lines, start)..lineIndexAt(lines, end - 1)) {
        if (index in blocks) continue
        val line = lines[index]
        val marker = LINE_MARKER.find(line.of(text))?.value.orEmpty()
        val from = maxOf(start, line.start + marker.length)
        val to = minOf(line.end, end)
        if (from >= to) continue
        val part = text.substring(from, to)
        if (part.isBlank()) continue
        result.add(from + (part.length - part.trimStart().length) until to - (part.length - part.trimEnd().length))
    }
    return result
}

private fun deletions(vararg ranges: IntRange): List<OffsetEdit> = ranges.map { OffsetEdit(it.first, it.last + 1, "") }

/** The deletions that remove the [style] marks around `[start, end)` or at its ends, or null when it is not marked. */
private fun unwrapEdits(
    text: String,
    start: Int,
    end: Int,
    style: InlineStyle,
): List<OffsetEdit>? {
    for (mark in style.forms) {
        val open = mark.open.length
        val close = mark.close.length
        val doubled = mark === style.form(true)
        if (start >= open && text.startsWith(mark.open, start - open) && text.startsWith(mark.close, end) &&
            (doubled || style.readsSingle(charBefore(text, start - open), charAt(text, end + close)))
        ) {
            return deletions(start - open until start, end until end + close)
        }
        if (end - start > open + close && text.startsWith(mark.open, start) &&
            text.startsWith(mark.close, end - close) &&
            (doubled || style.readsSingle(charBefore(text, start), charAt(text, end)))
        ) {
            return deletions(start until start + open, end - close until end)
        }
    }
    return null
}

private fun wrapEdits(
    text: String,
    start: Int,
    end: Int,
    style: InlineStyle,
): List<OffsetEdit> {
    val mark = markAround(text, start, end, style)
    return listOf(OffsetEdit(start, start, mark.open), OffsetEdit(end, end, mark.close))
}
