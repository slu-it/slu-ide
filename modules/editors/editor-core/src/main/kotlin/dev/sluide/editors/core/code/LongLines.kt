package dev.sluide.editors.core.code

import dev.sluide.editors.core.ExtensibleCodeEditor
import org.fxmisc.richtext.model.PlainTextChange
import org.fxmisc.richtext.model.StyleSpans
import org.fxmisc.richtext.model.StyleSpansBuilder
import org.fxmisc.richtext.model.StyledDocument
import org.fxmisc.richtext.model.TwoDimensional

/**
 * How many style spans a line of a RichTextFX area keeps (ADR 0199): one `Text` node per span, and laying them out
 * takes time quadratic in their number.
 */
internal const val MAX_SPANS_PER_LINE = 2000

/** How many characters a line may have before a code view stops wrapping (ADR 0199): wrapping is quadratic in them. */
internal const val MAX_WRAP_LINE = 20_000

/**
 * [spans] of a text whose lines have [lineLengths] (without their line breaks; as long as [spans] together) with at
 * most [MAX_SPANS_PER_LINE] spans per line: of a line with more, the first ones stay as they are and the rest of the
 * line drops every style class but [MASKED], which hides secrets such as the values of `.env` files (`safety.md`); a
 * line break keeps its style. [spans] itself if no line has more.
 */
internal fun capSpansPerLine(
    spans: StyleSpans<Collection<String>>,
    lineLengths: IntArray,
): StyleSpans<Collection<String>> {
    val builder = StyleSpansBuilder<Collection<String>>()
    var capped = false
    var line = 0
    // Where the current line ends (at its line break; the last one at the end of the text), and how many spans it has
    // so far.
    var lineEnd = lineLengths[0]
    var count = 0
    var position = 0
    for (span in spans) {
        val end = position + span.length
        while (position < end) {
            if (position > lineEnd) {
                lineEnd += 1 + lineLengths[++line]
                count = 0
            } else if (position == lineEnd) {
                builder.add(span.style, 1)
                position++
            } else {
                val pieceEnd = minOf(end, lineEnd)
                val kept = ++count <= MAX_SPANS_PER_LINE
                capped = capped || !kept
                builder.add(if (kept) span.style else beyondBudget(span.style), pieceEnd - position)
                position = pieceEnd
            }
        }
    }
    return if (capped) builder.create() else spans
}

/** The class that hides a secret, which a span past the budget keeps (`syntax.css`). */
private const val MASKED = ExtensibleCodeEditor.MASKED

/** The style of a span past the budget: only the class that hides a secret ([MASKED]), if [style] has it. */
private fun beyondBudget(style: Collection<String>): Collection<String> =
    if (MASKED in style) MASKED_ONLY else emptyList()

private val MASKED_ONLY = listOf(MASKED)

/**
 * Where and what to set so that [spans], meant for [from] of this document, leave no line with more than
 * [MAX_SPANS_PER_LINE] spans ([capSpansPerLine]): from the start of the first line they touch, with the styles the
 * touched lines have before and after them. [from] and [spans] themselves while no touched line has more.
 */
internal fun StyledDocument<*, *, Collection<String>>.withinSpanBudget(
    from: Int,
    spans: StyleSpans<Collection<String>>,
): Pair<Int, StyleSpans<Collection<String>>> {
    val to = from + spans.length()
    val first = offsetToPosition(from, TwoDimensional.Bias.Forward).major
    val last = offsetToPosition(to, TwoDimensional.Bias.Backward).major
    val start = getAbsolutePosition(first, 0)
    val before = getStyleSpans(start, from)
    val after = getStyleSpans(to, getAbsolutePosition(last, getParagraphLength(last)))
    if (before.count() + spans.count() + after.count() <= MAX_SPANS_PER_LINE) return from to spans
    val touched =
        StyleSpansBuilder<Collection<String>>()
            .addAll(before)
            .addAll(spans)
            .addAll(after)
            .create()
    return start to capSpansPerLine(touched, IntArray(last - first + 1) { getParagraphLength(first + it) })
}

/** How many spans with characters these are: an empty range has one span of none. */
private fun StyleSpans<*>.count(): Int = if (length() == 0) 0 else spanCount

/** A line of a text, counted from 0, and its [length] without the line break. */
internal data class LongLine(
    val line: Int,
    val length: Int,
)

/** The first line of [text] with more than [max] characters, or `null`. */
internal fun firstLongLine(
    text: CharSequence,
    max: Int = MAX_WRAP_LINE,
): LongLine? {
    var line = 0
    var start = 0
    while (start <= text.length) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        if (end - start > max) return LongLine(line, end - start)
        line++
        start = end + 1
    }
    return null
}

/**
 * The first of the lines that [changes] touched with more than [max] characters, or `null`. [changes] are one
 * multi-change of this document as `multiPlainChanges` gives them: all after the last one was made, each with the
 * offsets of the text the one before it left (`applyEdits` makes them from the end, undoing them reverses the order).
 * Whatever their order, they leave the text before the smallest of their offsets untouched, and the text after the
 * smallest of the rests behind their insertions (each counted in the text it left, from this document's length back).
 * The lines between are measured, in one pass; for a single change, exactly the lines it touched.
 */
internal fun StyledDocument<*, *, *>.longLineTouchedBy(
    changes: List<PlainTextChange>,
    max: Int = MAX_WRAP_LINE,
): LongLine? {
    var lengthAfter = length()
    var start = lengthAfter
    var rest = lengthAfter
    for (change in changes.asReversed()) {
        start = minOf(start, change.position)
        rest = minOf(rest, lengthAfter - change.insertionEnd)
        lengthAfter -= change.netLength
    }
    val first = offsetToPosition(start, TwoDimensional.Bias.Forward).major
    val last = offsetToPosition(length() - rest, TwoDimensional.Bias.Forward).major
    return (first..last).firstOrNull { getParagraphLength(it) > max }?.let { LongLine(it, getParagraphLength(it)) }
}
