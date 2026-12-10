package dev.sluide.editors.core.code

import dev.sluide.editors.core.StyledRange
import org.fxmisc.richtext.model.StyleSpan
import org.fxmisc.richtext.model.StyleSpans
import org.fxmisc.richtext.model.StyleSpansBuilder
import java.util.TreeSet

/**
 * The characters whose style differs between [old] and [new], two styles of the same text: from the first differing
 * character to the last. `null` if both style every character the same; spans may be split differently.
 */
internal fun <S> changedSpanRange(
    old: StyleSpans<S>,
    new: StyleSpans<S>,
): IntRange? {
    val length = maxOf(old.length(), new.length())
    val start = firstDifference(old.toList(), new.toList(), length) ?: return null
    val fromEnd = checkNotNull(firstDifference(old.reversed(), new.reversed(), length))
    return start until length - fromEnd
}

/** How many characters [old] and [new] style the same from their start; `null` if all [length] of them. */
private fun <S> firstDifference(
    old: List<StyleSpan<S>>,
    new: List<StyleSpan<S>>,
    length: Int,
): Int? {
    val olds = old.filter { it.length > 0 }
    val news = new.filter { it.length > 0 }
    var i = 0
    var j = 0
    // Where the current spans of old and new end, and how far both are the same.
    var oldEnd = olds.firstOrNull()?.length ?: 0
    var newEnd = news.firstOrNull()?.length ?: 0
    var same = 0
    while (i < olds.size && j < news.size) {
        if (olds[i].style != news[j].style) return same
        same = minOf(oldEnd, newEnd)
        if (oldEnd == same && ++i < olds.size) oldEnd += olds[i].length
        if (newEnd == same && ++j < news.size) newEnd += news[j].length
    }
    return if (same >= length) null else same
}

/**
 * [spans] with the styles [styleOf] gives (by the index in [ranges]) added on each of the [ranges] (sorted, not
 * overlapping, inclusive); the styles of [spans] stay. [spans] itself if there are no ranges.
 */
internal fun overlayRanges(
    spans: StyleSpans<Collection<String>>,
    ranges: List<IntRange>,
    styleOf: (index: Int) -> Collection<String>,
): StyleSpans<Collection<String>> {
    if (ranges.isEmpty()) return spans
    val builder = StyleSpansBuilder<Collection<String>>()
    var position = 0
    ranges.forEachIndexed { index, range ->
        if (range.first > position) builder.add(emptyList(), range.first - position)
        builder.add(styleOf(index), range.last + 1 - range.first)
        position = range.last + 1
    }
    if (spans.length() > position) builder.add(emptyList(), spans.length() - position)
    return spans.overlay(builder.create()) { token, added -> if (added.isEmpty()) token else token + added }
}

/**
 * [spans], which start at [offset] of the text, without the classes in [strip] and with the class of each of [ranges]
 * (text offsets, end exclusive) added where it lies in them, in the order of [ranges]: overlapping ranges add both
 * classes, the parts outside [spans] are dropped. Strips first, so ranges replace those whose classes are stripped.
 */
internal fun withStyledRanges(
    spans: StyleSpans<Collection<String>>,
    ranges: List<StyledRange>,
    offset: Int = 0,
    strip: Set<String> = emptySet(),
): StyleSpans<Collection<String>> {
    val stripped = if (strip.isEmpty()) spans else spans.mapStyles { style -> style.filterNot { it in strip } }
    val length = spans.length()
    // The ranges clamped to the spans and shifted by the offset, empty ones dropped, each with its index in [ranges].
    val placed =
        ranges.mapIndexedNotNull { index, range ->
            val from = maxOf(range.start - offset, 0)
            val to = minOf(range.end - offset, length)
            if (from < to) Placed(index, from, to) else null
        }
    if (placed.isEmpty()) return stripped
    val byStart = placed.sortedBy { it.from }
    val byEnd = placed.sortedBy { it.to }
    val builder = StyleSpansBuilder<Collection<String>>()
    // The ranges covering the current position, by their index in [ranges]: their classes go in list order.
    val active = TreeSet<Int>()
    var position = 0
    var nextStart = 0
    var nextEnd = 0
    while (nextEnd < byEnd.size) {
        val next = minOf(byStart.getOrNull(nextStart)?.from ?: Int.MAX_VALUE, byEnd[nextEnd].to)
        if (next > position) {
            builder.add(active.map { ranges[it].styleClass }, next - position)
            position = next
        }
        while (nextEnd < byEnd.size && byEnd[nextEnd].to == position) active.remove(byEnd[nextEnd++].index)
        while (nextStart < byStart.size && byStart[nextStart].from == position) active.add(byStart[nextStart++].index)
    }
    return stripped.overlay(builder.create()) { token, added -> if (added.isEmpty()) token else token + added }
}

/** A range of [withStyledRanges] clamped to the spans: the [index] in the list it came from, [from, to). */
private class Placed(
    val index: Int,
    val from: Int,
    val to: Int,
)
