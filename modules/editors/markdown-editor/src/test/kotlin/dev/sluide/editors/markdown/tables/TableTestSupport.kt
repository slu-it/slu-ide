package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markdown.editing.TextChange
import javafx.scene.control.IndexRange
import java.lang.management.ManagementFactory
import kotlin.test.assertTrue

internal const val CARET = '‸'

/** Splits a text with a caret (`‸`) or a selection (`«` `»`) into the text and the selection; none = caret at 0. */
internal fun unmark(marked: String): Pair<String, IndexRange> {
    val text = StringBuilder()
    var start = 0
    var end = 0
    for (c in marked) {
        when (c) {
            CARET -> {
                start = text.length
                end = start
            }

            '«' -> {
                start = text.length
            }

            '»' -> {
                end = text.length
            }

            else -> {
                text.append(c)
            }
        }
    }
    return text.toString() to IndexRange(start, end)
}

/** The inverse of [unmark]: a caret for an empty selection, else `«` `»` around it. */
internal fun mark(
    text: String,
    selection: IndexRange,
): String =
    if (selection.length == 0) {
        text.substring(0, selection.start) + CARET + text.substring(selection.start)
    } else {
        text.substring(0, selection.start) + "«" + text.substring(selection.start, selection.end) + "»" +
            text.substring(selection.end)
    }

/** The text after [this] change with the new selection marked; null when there is no change result. */
internal fun TextChange?.appliedTo(text: String): String? {
    if (this == null) return null
    var result = text
    for (edit in edits.sortedByDescending { it.start }) result = result.replaceRange(edit.start, edit.end, edit.text)
    return mark(result, selection)
}

private fun cpuNanos(block: () -> Unit): Long {
    val bean = ManagementFactory.getThreadMXBean()
    val before = bean.currentThreadCpuTime
    block()
    return bean.currentThreadCpuTime - before
}

/**
 * Runs [action] on [build] of a size and of twice that size and asserts that the thread's CPU time grew at most about
 * threefold (`docs/testing.md`, "Time limits"); the best of three runs each, after warming up.
 */
internal fun assertGrowsLinearly(
    build: (Int) -> String,
    size: Int = 40_000,
    action: (String) -> Unit,
) {
    val small = build(size)
    val large = build(size * 2)
    repeat(2) { action(small) }
    val smallTime = (1..3).minOf { cpuNanos { action(small) } }
    val largeTime = (1..3).minOf { cpuNanos { action(large) } }
    assertTrue(
        largeTime <= 3.5 * smallTime + 5_000_000,
        "2x the input took ${largeTime / 1000} us after ${smallTime / 1000} us",
    )
}
