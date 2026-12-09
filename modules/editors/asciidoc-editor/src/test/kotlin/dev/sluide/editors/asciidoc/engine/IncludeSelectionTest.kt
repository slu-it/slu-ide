package dev.sluide.editors.asciidoc.engine

import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.lang.management.ManagementFactory
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IncludeSelectionTest {
    private val numbered = (1..10).joinToString("\n") { "line $it" }

    private fun lines(vararg numbers: Int) = numbers.joinToString("\n") { "line $it" }

    @ParameterizedTest(name = "lines={0}")
    @CsvSource(
        delimiter = '|',
        value = [
            "2..4|2 3 4",
            "7|7",
            "1..2;5|1 2 5",
            "'1..2,5'|1 2 5",
            "8..-1|8 9 10",
            "9..|9 10",
            // As in Asciidoctor: an open range takes every line after the highest other number.
            "8..-1;3|3 8 9 10",
            "3;8..|3 8 9 10",
            "' 3'|3",
            "+3..+4|3 4",
            // Ranges in any order, overlapping and inside each other.
            "'7..8,2..3,3..4'|2 3 4 7 8",
            "1..6;2..3;5|1 2 3 4 5 6",
        ],
    )
    fun `lines selects ranges and single lines as Asciidoctor does`(
        spec: String,
        expected: String,
    ) {
        val selected = IncludeSelection.select(numbered, mapOf("lines" to spec))

        assertEquals(lines(*expected.split(' ').map(String::toInt).toIntArray()), selected.text)
    }

    @Test
    fun `lines wins over tags`() {
        val text = "tag::a[]\nin a\nend::a[]\nafter"

        assertEquals("after", IncludeSelection.select(text, mapOf("lines" to "4", "tag" to "a")).text)
    }

    private val tagged =
        """
        before
        // tag::a[]
        in a
        // tag::inner[]
        in inner
        // end::inner[]
        // end::a[]
        between
        // tag::b[]
        in b
        // end::b[]
        after
        """.trimIndent()

    @ParameterizedTest(name = "{0}={1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "tag|a|in a,in inner",
            "tag|b|in b",
            "tag|inner|in inner",
            "tag|!a|before,between,in b,after",
            "tags|a;b|in a,in inner,in b",
            "tags|'a,b'|in a,in inner,in b",
            "tags|a;!inner|in a",
            "tags|*|in a,in inner,in b",
            "tags|**|before,in a,in inner,between,in b,after",
            "tags|**;!a|before,between,in b,after",
            "tags|*;!b|in a,in inner",
            "tags|!*|before,between,after",
        ],
    )
    fun `tags select the tagged regions as Asciidoctor documents them`(
        attribute: String,
        value: String,
        expected: String,
    ) {
        val selected = IncludeSelection.select(tagged, mapOf(attribute to value))

        assertEquals(expected.split(',').joinToString("\n"), selected.text)
        assertEquals(emptyList(), selected.missingTags)
    }

    private val texts =
        mapOf(
            "nested" to
                "before|tag::a[]|in a|tag::inner[]|in inner|end::inner[]|after inner|end::a[]|between|tag::b[]|" +
                "in b|end::b[]|after",
            "crossed" to "tag::a[]|A|tag::b[]|B|end::a[]|C|end::b[]|D",
            "untagged" to "top|tag::x[]|X|tag::y[]|Y|end::x[]|Z|end::y[]|W|end::x[]|V",
            "inside" to "top|tag::a[]|A|tag::x[]|X|end::x[]|A2|end::a[]|tag::y[]|Y|end::y[]|end",
            "stray" to "before|end::b[]|after",
        ).mapValues { it.value.replace('|', '\n') }

    // The expected lines are what Asciidoctor 2.0.26's own include processing (SafeMode.UNSAFE, its reader on the same
    // files) selected for these texts and tags, checked once with all of them alike.
    @ParameterizedTest(name = "{0} tags={1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "nested|**;*|before,in a,in inner,after inner,between,in b,after",
            "nested|**;!*|before,between,after",
            "nested|!**;!a|in b",
            "nested|!**;a|in a,in inner,after inner",
            "nested|a;*|in a,in inner,after inner,in b",
            "nested|!a;*|in b",
            "nested|*;!inner|in a,after inner,in b",
            "nested|!inner;*|in a,after inner,in b",
            "nested|**;!inner|before,in a,after inner,between,in b,after",
            "nested|a;!*|in a,after inner",
            "crossed|a;b|A,B,C",
            "crossed|b|B,C",
            "crossed|!b;*|A,D",
            "crossed|**;!a|C,D",
            "crossed|*;!a|''",
            "crossed|a;*|A,B,C",
            "untagged|x;!y|X",
            "untagged|**;!x|top,Z,W,V",
            "untagged|!x;*|''",
            "untagged|x|X,Y",
            "untagged|!**;!a|X,Y,Z,W",
            "inside|!x;*|A,A2,Y",
            "inside|**;!x|top,A,A2,Y,end",
            "inside|*;!a|Y",
            "inside|!**;!x|A,A2,Y",
            "inside|!a;*|Y",
            "stray|b|''",
        ],
    )
    fun `tags select what Asciidoctor's own include selects`(
        text: String,
        tags: String,
        expected: String,
    ) {
        val selected = IncludeSelection.select(texts.getValue(text), mapOf("tags" to tags))

        assertEquals(expected.split(',').joinToString("\n"), selected.text)
    }

    @Test
    fun `a crossed end tag closes its own tag, not the outermost`() {
        // As Asciidoctor's reader: end::a closes a (tag_stack.delete_at), b stays the active tag; end::x then closes
        // x, so E is not selected.
        val text = "tag::x[]|X|tag::a[]|A|tag::b[]|B|end::a[]|C|end::b[]|D|end::x[]|E".replace('|', '\n')

        assertEquals("X\nA\nB\nC\nD", IncludeSelection.select(text, mapOf("tags" to "x;a;b")).text)
    }

    @Test
    fun `a tag asked for but not in the text is reported`() {
        val selected = IncludeSelection.select(tagged, mapOf("tags" to "a;nope;!b"))

        assertEquals("in a\nin inner", selected.text)
        assertEquals(listOf("nope"), selected.missingTags)
    }

    @Test
    fun `a tag directive needs its brackets at the line's end or before a blank`() {
        val text = "tag::a[]\none\nend::a[]x\ntwo\nend::a[] \nthree"

        assertEquals("one\nend::a[]x\ntwo", IncludeSelection.select(text, mapOf("tag" to "a")).text)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = ["leveloffset|+1", "tag|!", "tag|''", "tags|;", "lines|4..2", "lines|3..0", "lines|''"],
    )
    fun `without a selection the whole text is kept, tag directives too`(
        attribute: String,
        value: String,
    ) {
        assertEquals(tagged, IncludeSelection.select(tagged, mapOf(attribute to value)).text)
    }

    @Test
    fun `a line number below the first line ends the selection there, as in Asciidoctor`() {
        assertEquals("", IncludeSelection.select(numbered, mapOf("lines" to "0..3")).text)
        assertEquals("", IncludeSelection.select(numbered, mapOf("lines" to "2;;4")).text)
        assertEquals("", IncludeSelection.select(numbered, mapOf("lines" to "-99999999999999999999..3")).text)
    }

    // A document's include can name any number: a range up to it is not spelled out line by line.
    @ParameterizedTest(name = "lines={0}")
    @CsvSource(
        delimiter = '|',
        value = ["1..2000000000|1 2 3 4 5 6 7 8 9 10", "2;99999999999999999999|2", "2..99999999999|2 3 4 5 6 7 8 9 10"],
    )
    fun `lines with huge numbers select at once`(
        spec: String,
        expected: String,
    ) {
        val selected =
            assertTimeoutPreemptively(Duration.ofSeconds(5)) {
                IncludeSelection.select(numbered, mapOf("lines" to spec))
            }

        assertEquals(lines(*expected.split(' ').map(String::toInt).toIntArray()), selected.text)
    }

    /**
     * A long `lines` spec on a long file, the shape that made the selection walk every range for every line. Asserts
     * how the time grows (docs/testing.md, "Portability"): four times the spec and the file take about four times as
     * long when linear, sixteen times when quadratic. The best of a few runs after a warm-up keeps JIT noise out; the
     * time is this thread's CPU time. A generous cap catches a slow selection that grows linearly.
     */
    @Test
    fun `lines selects in linear time`() {
        val quarter = spec(LINES / 4) to numberedLines(LINES / 4)
        val full = spec(LINES) to numberedLines(LINES)
        select(quarter)

        val quarterNanos = bestOf(quarter)
        val fullNanos = bestOf(full)

        assertTrue(fullNanos < CAP_NANOS, "$LINES lines took ${fullNanos / 1_000_000} ms")
        val ratio = fullNanos.toDouble() / maxOf(quarterNanos, 1)
        assertTrue(ratio <= MAX_RATIO, "4x the spec and lines took ${"%.1f".format(ratio)}x the time")
    }

    /** Every 25th of [lines] lines as its own number: about 22 KB for 100,000 lines. */
    private fun spec(lines: Int) = (1..lines step 25).joinToString(";")

    private fun numberedLines(count: Int) = (1..count).joinToString("\n") { "line $it" }

    private fun select(input: Pair<String, String>) =
        IncludeSelection.select(input.second, mapOf("lines" to input.first))

    private val threads = ManagementFactory.getThreadMXBean()

    private fun bestOf(input: Pair<String, String>): Long =
        (1..RUNS).minOf {
            val start = threads.currentThreadCpuTime
            select(input)
            threads.currentThreadCpuTime - start
        }

    private companion object {
        const val LINES = 100_000
        const val RUNS = 3
        const val MAX_RATIO = 8.0
        const val CAP_NANOS = 5_000_000_000L
    }
}
