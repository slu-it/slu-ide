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

    companion object {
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
