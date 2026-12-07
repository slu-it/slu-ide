package dev.sluide.editors.markdown.checks

import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/** [WordCount]: what counts as a word of a Markdown document, and the label of the status item. */
class WordCountTest {
    private fun words(markdown: String) = WordCount.words(markdown)

    @Test
    fun `prose is counted by words, across lines, headings, lists and quotes`() {
        assertEquals(4, words("Hello brave new world."))
        assertEquals(2, words("one\ntwo"))
        assertEquals(5, words("# Title here\n\n- item one\n\n> quoted"))
        assertEquals(0, words(""))
        assertEquals(0, words("  \n\n * \n---\n"))
    }

    @Test
    fun `fenced and indented code, code spans, front matter and HTML are not words`() {
        assertEquals(1, words("keep\n\n```kotlin\nval a = 1 two three\n```\n"))
        assertEquals(1, words("keep\n\n    indented code here\n"))
        assertEquals(2, words("keep `code span words` this"))
        assertEquals(1, words("---\ntitle: front matter words\n---\nbody"))
        assertEquals(1, words("<div>html block words</div>\n\nbody"))
        assertEquals(3, words("a <b class=\"x y z\">bold</b> c"))
        assertEquals(1, words("body\n\n[ref]: https://example.com/some/path \"a title here\"\n"))
    }

    @Test
    fun `a link counts its text, not its destination, an autolink and an image no word`() {
        assertEquals(2, words("[link text](https://example.com/some/long/path)"))
        assertEquals(1, words("see <https://example.com/some/long/path>"))
        assertEquals(1, words("see https://example.com/some/long/path"))
        assertEquals(3, words("see https://example.com/x and more"))
        assertEquals(1, words("a ![alt text words](img/a.png)"))
        assertEquals(3, words("[one][ref] two three\n\n[ref]: https://example.com"))
    }

    @Test
    fun `an autolink ends the word before it, a link with more than its URL is counted`() {
        assertEquals(2, words("foo<https://example.com/x>bar"))
        assertEquals(2, words("see www.example.com now"))
        assertEquals(5, words("see [www.example.com](https://example.com) now"), "a written link is counted")
        assertEquals(1, words("<me@example.com> hi"))
        assertEquals(1, words("[**bold**](https://example.com/x)"))
        assertEquals(4, words("[https://example.com/x*a*](https://example.com/x)"))
        assertEquals(1, words("[plain](https://example.com/x)"))
    }

    @Test
    fun `known limit - a link after an escaped pipe in a table cell is not counted`() {
        // commonmark-java 0.30 puts the source spans of inlines in a table cell one character early after each \|, so
        // the link starts at the "b" and not at its bracket and is taken for an autolink. Pinned, not worked around:
        // with the spans right this would be 5 (h, a, b, x, y).
        assertEquals(3, words("| h |\n|---|\n| a\\|b [x y](u) |"))
    }

    @Test
    fun `words continue through emphasis and break at cells and inline code`() {
        assertEquals(1, words("**bold**ing"))
        assertEquals(1, words("foo*bar*baz"))
        assertEquals(1, words("~~gone~~ing"))
        assertEquals(2, words("| a | b |\n|---|---|\n"))
        assertEquals(2, words("foo`x`bar"))
    }

    @Test
    fun `inline and display math is no word`() {
        assertEquals(1, words("word \$x + y\$"))
        assertEquals(1, words("word\n\n```math\na + b\n```\n"))
    }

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
        assertEquals(expected, words(text))
    }

    @Test
    fun `every ideograph is a word of its own, kana and Hangul count as other letters`() {
        assertEquals(4, words("你好世界"))
        assertEquals(4, words("日本語 text"))
        assertEquals(3, words("你好 world"))
        assertEquals(2, words("ひらがな カタカナ"))
        assertEquals(2, words("한국어 문장"))
    }

    @Test
    fun `the selection is counted as its own fragment, without its markup, clamped to the text`() {
        val text = "---\na b\n---\n**bold** [link](http://x.com/a/b) text"
        assertEquals(3, WordCount.selectedWords(text, IndexRange(text.indexOf("**"), text.length)))
        assertEquals(3, WordCount.selectedWords("# Heading words\n> quote", IndexRange(0, 23)))
        assertEquals(
            4,
            WordCount.selectedWords("---\na b\n---\nc d", IndexRange(0, 15)),
            "no front matter in a fragment",
        )
        assertEquals(null, WordCount.selectedWords("one two", IndexRange(3, 3)))
        assertEquals(1, WordCount.selectedWords("one two", IndexRange(4, 99)), "the end is clamped")
        assertEquals(1, WordCount.selectedWords("one two", IndexRange(-5, 3)), "the start is clamped")
        assertEquals(0, WordCount.selectedWords("one two", IndexRange(3, 4)), "a space holds no word")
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
        assertEquals(expected, WordCount.label(words, null, NumberFormat.getIntegerInstance(Locale.US)))
    }

    @Test
    fun `the label with a selection says how many of all`() {
        val us = NumberFormat.getIntegerInstance(Locale.US)
        assertEquals("56 of 1,234 words", WordCount.label(1234, 56, us))
        assertEquals("0 of 1,234 words", WordCount.label(1234, 0, us))
        assertEquals("1 of 1 word", WordCount.label(1, 1, us))
        assertEquals("1,200 of 5,000 words", WordCount.label(5000, 1200, us))
    }

    @Test
    fun `the label groups digits as the format does`() {
        assertEquals(
            "1.234 words · 7 min",
            WordCount.label(1234, null, NumberFormat.getIntegerInstance(Locale.GERMANY)),
        )
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `a hostile word of one mebibyte, deep quotes and many tiny blocks are counted in bounded time`() {
        assertEquals(1, words("a".repeat(1 shl 20)))
        assertEquals(1, words(">".repeat(50_000) + " deep"))
        assertEquals(10_000, words((0 until 10_000).joinToString("\n\n") { "w$it" }))
        assertEquals((1 shl 18), words("你".repeat(1 shl 18)))
    }
}
