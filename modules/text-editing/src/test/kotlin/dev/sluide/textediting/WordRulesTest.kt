package dev.sluide.textediting

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/** [WordRules]: what a word is. */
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

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `a hostile word of one mebibyte and as many ideographs are counted in bounded time`() {
        assertEquals(1, WordRules.count("a".repeat(1 shl 20)))
        assertEquals(1 shl 18, WordRules.count("你".repeat(1 shl 18)))
    }
}
