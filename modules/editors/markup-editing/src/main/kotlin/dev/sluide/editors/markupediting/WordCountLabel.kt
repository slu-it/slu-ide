package dev.sluide.editors.markupediting

import dev.sluide.editors.core.WordCountResult
import java.text.NumberFormat

/** Words a reader gets through in a minute, for the reading time. */
internal const val WORDS_PER_MINUTE = 200

/**
 * The label of the word count status item: "1,234 words · 7 min" or, with words selected, "56 of 1,234 words"; digits
 * grouped as [format] does.
 */
fun wordCountLabel(
    result: WordCountResult,
    format: NumberFormat = NumberFormat.getIntegerInstance(),
): String {
    val words = result.words
    val selected = result.selected
    val unit = if (words == 1) "word" else "words"
    val total = "${format.format(words.toLong())} $unit"
    if (selected != null) return "${format.format(selected.toLong())} of $total"
    return when {
        words == 0 -> total
        words < WORDS_PER_MINUTE -> "$total · < 1 min"
        else -> "$total · ${(words + WORDS_PER_MINUTE - 1) / WORDS_PER_MINUTE} min"
    }
}
