package dev.sluide.editors.markupediting

import dev.sluide.editors.core.WordCountResult
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.text.NumberFormat
import java.util.Locale
import kotlin.test.assertEquals

/** [wordCountLabel]: the label of the status item. */
class WordCountLabelTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = [
            "0|0 words", "1|1 word · < 1 min", "2|2 words · < 1 min", "199|199 words · < 1 min",
            "200|200 words · 1 min", "201|201 words · 2 min", "400|400 words · 2 min", "1234|1,234 words · 7 min",
            "1400|1,400 words · 7 min",
        ],
    )
    fun `the label without a selection counts words and minutes at 200 words a minute`(
        words: Int,
        expected: String,
    ) {
        assertEquals(expected, wordCountLabel(WordCountResult(words, null), NumberFormat.getIntegerInstance(Locale.US)))
    }

    @Test
    fun `the label with a selection says how many of all`() {
        val us = NumberFormat.getIntegerInstance(Locale.US)
        assertEquals("56 of 1,234 words", wordCountLabel(WordCountResult(1234, 56), us))
        assertEquals("0 of 1,234 words", wordCountLabel(WordCountResult(1234, 0), us))
        assertEquals("1 of 1 word", wordCountLabel(WordCountResult(1, 1), us))
        assertEquals("1,200 of 5,000 words", wordCountLabel(WordCountResult(5000, 1200), us))
    }

    @Test
    fun `the label groups digits as the format does`() {
        assertEquals(
            "1.234 words · 7 min",
            wordCountLabel(WordCountResult(1234, null), NumberFormat.getIntegerInstance(Locale.GERMANY)),
        )
    }
}
