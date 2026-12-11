package dev.sluide.editors.core.code

import dev.sluide.editors.core.WordCountResult
import dev.sluide.editors.core.WordCounter
import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.TextEncoding
import javafx.scene.control.IndexRange
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.Executor

/**
 * What the words and size items are counted from, taken on the FX thread: the editor's [text] and [selection], the
 * [encoding] and [ending] saving writes, whether the file has an encoding at all ([valid]), and the [counter] of the
 * words, `null` for none.
 */
internal class CountSnapshot(
    val text: String,
    val selection: IndexRange,
    val encoding: TextEncoding,
    val ending: LineEnding,
    val valid: Boolean,
    val counter: WordCounter?,
)

/** The counted [words] (`null`: no words item), the size in [bytes], and whether the file has an encoding ([valid]). */
internal data class DocumentCounts(
    val words: WordCountResult?,
    val bytes: Long,
    val valid: Boolean,
)

/** Counts what [snapshot] holds; off the FX thread. */
internal fun countDocument(snapshot: CountSnapshot): DocumentCounts =
    DocumentCounts(
        snapshot.counter?.count(snapshot.text, snapshot.selection),
        encodedSize(snapshot.text, snapshot.encoding, snapshot.ending),
        snapshot.valid,
    )

/**
 * The bytes saving writes for [text] (held with `\n` line breaks) in [encoding] with [ending]
 * (`SavedFormat.encode(text).size`), counted without encoding it. A character [encoding] cannot store (a lone surrogate,
 * a character outside Windows-1252), for which saving refuses the file, counts as one byte, the `?` that
 * `String.toByteArray` puts in its place.
 */
internal fun encodedSize(
    text: CharSequence,
    encoding: TextEncoding,
    ending: LineEnding,
): Long {
    val utf8 = encoding == TextEncoding.UTF_8
    var bytes = 0L
    var index = 0
    while (index < text.length) {
        val char = text[index]
        val pair =
            Character.isHighSurrogate(char) && index + 1 < text.length && Character.isLowSurrogate(text[index + 1])
        bytes +=
            when {
                char == '\n' -> ending.separator.length
                !utf8 || char.code < 0x80 || (Character.isSurrogate(char) && !pair) -> 1
                pair -> 4
                char.code < 0x800 -> 2
                else -> 3
            }
        index += if (pair) 2 else 1
    }
    return bytes
}

/**
 * The size item: [bytes] in decimal units, `812 B`, `4.3 kB`, `100 kB`, `1.0 MB`, ... `GB`: one decimal below 100 of a
 * unit, none from 100 on, each rounded half up; a size that would round to 1000 of a unit is shown in the next one
 * (`999,950` bytes: `1.0 MB`). The digits, the decimal separator and the grouping are [locale]'s.
 */
internal fun sizeLabel(
    bytes: Long,
    locale: Locale,
): String {
    if (bytes < 1000) return "${numberFormat(locale, 0).format(bytes)} B"
    var unit = 1000L
    var index = 0
    while (true) {
        val name = SIZE_UNITS[index]
        // Half up, in whole numbers: a Double would round 4.25 down.
        val tenths = (bytes * 10 + unit / 2) / unit
        if (tenths < 1000) return "${numberFormat(locale, 1).format(BigDecimal.valueOf(tenths, 1))} $name"
        val whole = (bytes + unit / 2) / unit
        if (whole < 1000 || index == SIZE_UNITS.lastIndex) return "${numberFormat(locale, 0).format(whole)} $name"
        unit *= 1000
        index++
    }
}

private val SIZE_UNITS = listOf("kB", "MB", "GB")

/**
 * [locale]'s numbers (its digits, separator and grouping) with at least [fractions] decimals; the sizes formatted have
 * no more (a whole number, or tenths as a `BigDecimal` of scale 1), so none is rounded.
 */
private fun numberFormat(
    locale: Locale,
    fractions: Int,
) = NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = fractions }

/**
 * The size item's tooltip: the exact [bytes], `4,321 bytes` (`1 byte`), grouped by [format]; for a file that is no
 * encoding ([valid] false), whose size is the text's in UTF-8, it says so.
 */
internal fun sizeTooltip(
    bytes: Long,
    valid: Boolean,
    format: NumberFormat,
): String {
    val exact = "${format.format(bytes)} ${if (bytes == 1L) "byte" else "bytes"}"
    return if (valid) exact else "$exact as UTF-8 (the file is neither valid UTF-8 nor Windows-1252)"
}

/** The words item: `1,234 words` (`1 word`), with words selected `56 of 1,234 words`; digits grouped by [format]. */
internal fun wordsLabel(
    result: WordCountResult,
    format: NumberFormat,
): String {
    val words = result.words
    val total = "${format.format(words.toLong())} ${if (words == 1) "word" else "words"}"
    val selected = result.selected ?: return total
    return "${format.format(selected.toLong())} of $total"
}

/**
 * Counts with [counter] on [executor] and hands the result of the latest count to [publish] through [dispatch] (the FX thread): a
 * result is dropped when something it was counted from [changed] or another count started meanwhile, and after
 * [close]. Called on the dispatch thread; FX-free.
 */
internal class LatestCount<S, R>(
    private val executor: Executor,
    private val dispatch: (Runnable) -> Unit,
    private val counter: (S) -> R,
    private val publish: (R) -> Unit,
) {
    /** One more with every count and change; a result is published only for the latest. */
    private var version = 0
    private var closed = false

    /** Counts [snapshot], taken now, and publishes its result unless it is stale by then. */
    fun count(snapshot: S) {
        if (closed) return
        val mine = ++version
        executor.execute {
            val result = counter(snapshot)
            dispatch(Runnable { if (!closed && mine == version) publish(result) })
        }
    }

    /** Something a count reads changed: the result of a count started before is stale. */
    fun changed() {
        version++
    }

    /** Counts and publishes nothing from now on. */
    fun close() {
        closed = true
    }
}
