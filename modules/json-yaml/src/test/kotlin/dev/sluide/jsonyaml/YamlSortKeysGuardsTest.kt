package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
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
    fun `an anchor redefined before the alias still counts`() {
        val text = "c: &x 1\nb: &x 2\nd: *x\n"
        assertEquals(FormatOutcome.Changed(0, 22, "b: &x 2\nc: &x 1\nd: *x\n", 8), SortKeys.yaml(text, null, 0))
    }

    @Test
    fun `an anchor in an earlier document does not serve a later alias`() {
        val text = "a: &x 1\n---\nb: &y 1\na: *y\n"
        assertEquals(FormatOutcome.Refused("Sorting would put *y before &y."), SortKeys.yaml(text, null, 0))
    }

    companion object {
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
