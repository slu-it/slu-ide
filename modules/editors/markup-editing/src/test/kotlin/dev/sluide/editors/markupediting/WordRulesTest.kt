package dev.sluide.editors.markupediting

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/** [WordRules] and [wordCountLabel]: what a word is, and the label of the status item. */
class WordRulesTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = [
            "don't can't|2", "it’s here|2", "well-known fact|2", "a - b|2", "rock 'n' roll|3", "'tis|1", "a--b|2",
            "1,234.56 and 3.14|3", "1, 2|2", "snake_case|2", "naive cafe|2",
            "a\u0301b|1", "a\u093Eb|1", "a\u20DDb|1", "a.5|2", "5.a|2", "a,b|2", "x.|1", "hello!|1",
            "end-|1", "-start|1",
        ],
    )
    fun `a word is letters, digits and marks, with apostrophes and hyphens and digit separators inside`(
        text: String,
        expected: Int,
    ) {
        assertEquals(expected, WordRules.count(text))
    }

    @Test
    fun `every ideograph is a word of its own, kana and Hangul count as other letters`() {
        assertEquals(4, WordRules.count("你好世界"))
        assertEquals(4, WordRules.count("日本語 text"))
        assertEquals(3, WordRules.count("你好 world"))
        assertEquals(2, WordRules.count("ひらがな カタカナ"))
        assertEquals(2, WordRules.count("한국어 문장"))
    }

    @Test
    fun `a text without a word has none`() {
        assertEquals(0, WordRules.count(""))
        assertEquals(0, WordRules.count("  \n * --- "))
    }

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

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `a hostile word of one mebibyte and as many ideographs are counted in bounded time`() {
        assertEquals(1, WordRules.count("a".repeat(1 shl 20)))
        assertEquals(1 shl 18, WordRules.count("你".repeat(1 shl 18)))
    }
}
