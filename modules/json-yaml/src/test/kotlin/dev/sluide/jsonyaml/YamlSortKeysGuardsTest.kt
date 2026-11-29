package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.Collections
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.logging.SimpleFormatter
import java.util.stream.Stream

/** What YAML Sort Keys refuses, the safety re-check, the size guard and cancelling. */
class YamlSortKeysGuardsTest {
    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("syntaxErrors")
    fun `refuses invalid YAML with the line of the error, also with a selection`(
        name: String,
        text: String,
        line: Int,
    ) {
        val expected = FormatOutcome.Refused("Line $line has a syntax error.")
        assertEquals(expected, SortKeys.yaml(text, null, 0))
        assertEquals(expected, SortKeys.yaml(text, FormatScope(0, 3), 0))
    }

    @Test
    fun `an unclosed flow sequence is reported where the parser stops`() {
        assertEquals(FormatOutcome.Refused("Line 3 has a syntax error."), SortKeys.yaml("a: 1\nb: [2\nc: 3\n", null, 0))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("nestings")
    fun `refuses nesting past 200 levels and allows 200`(
        name: String,
        opening: String,
        closing: String,
        leaf: String,
    ) {
        val deep = FormatOutcome.Refused("The text is nested deeper than 200 levels.")
        assertEquals(deep, SortKeys.yaml(opening.repeat(201) + leaf + closing.repeat(201), null, 0))
        assertEquals(FormatOutcome.Unchanged, SortKeys.yaml(opening.repeat(200) + leaf + closing.repeat(200), null, 0))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("anchorRefusals")
    fun `refuses when an alias would come before its anchor`(
        name: String,
        text: String,
        alias: String,
    ) {
        val expected = FormatOutcome.Refused("Sorting would put *$alias before &$alias.")
        assertEquals(expected, SortKeys.yaml(text, null, 0))
    }

    @Test
    fun `an alias that was undefined in the input does not stop the sort`() {
        val text = "b: *gone\na: 1\n"
        assertEquals(FormatOutcome.Changed(0, 14, "a: 1\nb: *gone\n", 5), SortKeys.yaml(text, null, 0))
    }

    @Test
    fun `the same alias undefined twice in the input stays undefined twice`() {
        val text = "b: *x\na: *x\n"
        assertEquals(FormatOutcome.Changed(0, 12, "a: *x\nb: *x\n", 0), SortKeys.yaml(text, null, 6))
    }

    @Test
    fun `a second alias that sorting leaves without its anchor is refused although one was undefined already`() {
        assertEquals(
            FormatOutcome.Refused("Sorting would put *x before &x."),
            SortKeys.yaml("a: *x\nc: &x 1\nb: *x\n", null, 0),
        )
    }

    @Test
    fun `refuses to move a clip block scalar to the end of a text without a final line break`() {
        // the scalar would lose its last line break: a known limit
        assertEquals(refused, SortKeys.yaml("b: |\n  text\na: 1", null, 0))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("anchorRedefinitions")
    fun `refuses when sorting would change which node an alias reads inside an anchored collection`(
        name: String,
        text: String,
    ) {
        assertEquals(refused, SortKeys.yaml(text, null, 0))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("selfReferences")
    fun `refuses to check an alias to an anchor whose collection refers back to an outer anchor`(
        name: String,
        text: String,
    ) {
        val message = "Sort Keys can't check aliases to self-referencing anchors; nothing was changed."
        assertEquals(FormatOutcome.Refused(message), SortKeys.yaml(text, null, 0))
    }

    @Test
    fun `refuses when sorting would move a redefined anchor of a collection past its alias`() {
        assertEquals(refused, SortKeys.yaml("c: &x [1]\nb: &x [2]\nd: *x\n", null, 0))
    }

    @Test
    fun `refuses when sorting would move a redefined anchor past the alias that reads it`() {
        val text = "c: &x 1\nb: &x 2\nd: *x\n"
        assertEquals(refused, SortKeys.yaml(text, null, 0))
    }

    @Test
    fun `an anchor in an earlier document does not serve a later alias`() {
        val text = "a: &x 1\n---\nb: &y 1\na: *y\n"
        assertEquals(FormatOutcome.Refused("Sorting would put *y before &y."), SortKeys.yaml(text, null, 0))
    }

    private val refused = FormatOutcome.Refused("Sort Keys would change the data; nothing was changed.")

    private fun sort(
        text: String,
        tamper: (String) -> String,
        scope: FormatScope? = null,
    ) = YamlSortKeys(tamper = tamper).sort(text, scope, 0) { false }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("tampers")
    fun `refuses when a step changes the data`(
        name: String,
        text: String,
        broken: String,
    ) {
        assertEquals(refused, sort(text, { broken }))
    }

    @Test
    fun `refuses a sorted selection when a step changes it`() {
        val text = "m:\n  b: {y: 1, x: 2}\nz: 0\n"
        val scope = FormatScope(text.indexOf("{y"), text.indexOf("x: 2") + 4)
        assertEquals(refused, sort(text, { it.replace("2", "7") }, scope))
    }

    @Test
    fun `accepts a step that only reorders keys`() {
        val outcome = sort("b: 1\nc: 3\na: 2\n", { "c: 3\nb: 1\na: 2\n" })
        assertEquals(FormatOutcome.Changed(0, 15, "c: 3\nb: 1\na: 2\n", 5), outcome)
    }

    @Test
    fun `a re-check mismatch logs one error without the text`() {
        val logger = Logger.getLogger("dev.sluide.jsonyaml.FormatFinish")
        val records = Collections.synchronizedList(mutableListOf<LogRecord>())
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    records += record
                }

                override fun flush() {}

                override fun close() {}
            }
        logger.addHandler(handler)
        try {
            sort("secret: 1\na: 2\n", { it.replace("1", "9") })
        } finally {
            logger.removeHandler(handler)
        }
        val record = records.single()
        val message = SimpleFormatter().formatMessage(record)
        assertEquals(Level.SEVERE, record.level)
        assertTrue("Sort Keys" in message, message)
        assertTrue("secret" !in message && "9" !in message, message)
    }

    @Test
    fun `the size guard refuses a result past the limit and allows one at the limit`() {
        val text = "b: 1\na: 2\n"
        assertEquals(
            FormatOutcome.Changed(0, text.length, "a: 2\nb: 1\n", 5),
            YamlSortKeys(maxLength = text.length).sort(text, null, 0) { false },
        )
        assertEquals(
            FormatOutcome.Refused("The result would be larger than 64 MiB."),
            YamlSortKeys(maxLength = text.length - 1).sort(text, null, 0) { false },
        )
    }

    @Test
    fun `cancelling answers null`() {
        assertNull(SortKeys.yaml("b: 1\na: 2\n", null, 0) { true })
    }

    @Test
    fun `every poll of a big text can cancel`() {
        val text = "- b: 1\n  a: 2\n".repeat(2000)
        var polls = 0
        SortKeys.yaml(text, null, 0) {
            polls++
            false
        }
        val total = polls
        assertTrue(total > 4, "polled $total times")
        for (cancelAt in 1..total) {
            var n = 0
            assertNull(SortKeys.yaml(text, null, 0) { ++n == cancelAt }, "cancelled at poll $cancelAt of $total")
        }
    }

    companion object {
        @JvmStatic
        fun selfReferences(): Stream<Arguments> {
            val twice = "c: &x\n  m: 1\n  r: &y\n    b: *x\nb: &x\n  m: 2\n  r: &y\n    b: *x\n"
            return Stream.of(
                Arguments.of("two collections that point to different outer anchors", twice + "d: *y\n"),
                Arguments.of("read through a merge key", twice + "d:\n  <<: *y\n"),
                Arguments.of(
                    "in sequences",
                    "c: &x\n  - 1\n  - &y [*x]\nb: &x\n  - 2\n  - &y [*x]\nd: *y\n",
                ),
                Arguments.of("an anchor that refers to itself", "b: &y\n  k: *y\na:\n  c: &y\n    k: *y\nz: *y\n"),
            )
        }

        @JvmStatic
        fun anchorRedefinitions(): Stream<Arguments> =
            Stream.of(
                Arguments.of("in a flow mapping", "q: &x {b: &x 1, a: &x 2}\nz: *x\n"),
                Arguments.of("in a block mapping", "q: &x\n  b: &x 1\n  a: &x 2\nz: *x\n"),
                Arguments.of("behind a merge key", "base: &b\n  y: &b {k: 1}\n  x: &b {k: 2}\nuse:\n  <<: *b\n"),
                Arguments.of("an alias to the collection itself", "p: &x 1\nq: &x\n  b: *x\n  a: &x 1\n"),
            )

        @JvmStatic
        fun tampers(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a value", "b: 1\na: 2\n", "a: 2\nb: 9\n"),
                Arguments.of("values swapped between keys", "b: 1\na: 2\n", "a: 1\nb: 2\n"),
                Arguments.of("two duplicate keys swapped", "b: 0\na: 1\na: 2\n", "a: 2\na: 1\nb: 0\n"),
                Arguments.of("both undefined aliases swap names", "b: *p\na: *q\n", "a: *p\nb: *q\n"),
                Arguments.of("three duplicates reordered", "b: 0\na: 1\na: 2\na: 3\n", "a: 1\na: 3\na: 2\nb: 0\n"),
                Arguments.of("a dropped member", "b: 1\na: 2\n", "a: 2\n"),
                Arguments.of("a scalar style", "b: 1\na: 2\n", "a: \"2\"\nb: 1\n"),
                Arguments.of("a tag", "b: 1\na: 2\n", "a: !!str 2\nb: 1\n"),
                Arguments.of("an anchor name", "b: &p 1\nc: *p\na: 2\n", "a: 2\nb: &q 1\nc: *q\n"),
                Arguments.of("only the target of an alias", "d: &p 1\nb: &p 2\nc: *p\n", "b: &p 2\nd: &p 1\nc: *p\n"),
                Arguments.of("a flow style", "b: [1]\na: 2\n", "a: 2\nb:\n  - 1\n"),
                Arguments.of("a member moved into a nested mapping", "b: 1\na:\n  c: 2\n", "a:\n  c: 2\n  b: 1\n"),
                Arguments.of("invalid text", "b: 1\na: 2\n", "a: [2\nb: 1\n"),
                Arguments.of("an extra document", "b: 1\na: 2\n", "a: 2\nb: 1\n---\nx: 1\n"),
                Arguments.of("a key that became a value", "b: 1\na: 2\n", "a: 2\nb: 1\nc: 3\n"),
            )

        @JvmStatic
        fun anchorRefusals(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a sibling", "b: &x 1\na: *x\n", "x"),
                Arguments.of("inside a nested mapping", "m:\n  b: &y [1]\n  a: *y\n", "y"),
                Arguments.of("a flow mapping", "{b: &z 1, a: *z}\n", "z"),
                Arguments.of("the anchor on a nested mapping", "b: &m {p: 1}\na:\n  q: *m\n", "m"),
                Arguments.of("an anchor on a key", "&k b: 1\na: *k\n", "k"),
            )

        @JvmStatic
        fun nestings(): Stream<Arguments> =
            Stream.of(
                Arguments.of("flow sequences", "[", "]", "1"),
                Arguments.of("flow mappings", "{a: ", "}", "1"),
            )

        @JvmStatic
        fun syntaxErrors(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a tab as indentation", "a: 1\nb:\n\t- 2\n", 3),
                Arguments.of("a bad mapping value", "a: 1\nb: 2: 3\n", 2),
                Arguments.of("a bad second document", "a: 1\n---\n- x\ny: 1\n", 4),
            )
    }
}
