package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

class TableFormatActionTest {
    private fun run(marked: String): String? {
        val (text, selection) = unmark(marked)
        return formatTable(text, selection.end).appliedTo(text)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    fun `formats the table at the caret and keeps the caret in its cell`(
        name: String,
        marked: String,
        expected: String?,
    ) {
        assertEquals(expected, run(marked))
    }

    @Test
    fun `a formatted table needs no edit`() {
        val text = "intro\n\n| a   | b   |\n| --- | --- |\n| 1   | 2   |"
        assertEquals(emptyList(), formatTable(text, text.indexOf('2'))?.edits)
    }

    companion object {
        @JvmStatic
        fun cases(): Stream<Arguments> =
            Stream.of(
                Arguments.of("header cell", "|a‸|b|\n|-|-|\n|1|2|", "| ‸a   | b   |\n| --- | --- |\n| 1   | 2   |"),
                Arguments.of(
                    "right aligned cell",
                    "|a|b|\n|-|--:|\n|1|2‸|",
                    "| a   |   b |\n| --- | --: |\n| 1   |   ‸2 |",
                ),
                Arguments.of(
                    "delimiter row counts as the header",
                    "|a|b|\n|-|-‸|\n|1|2|",
                    "| a   | ‸b   |\n| --- | --- |\n| 1   | 2   |",
                ),
                Arguments.of("in a quote", "> |a|\n> |-|\n> |1‸|", "> | a   |\n> | --- |\n> | ‸1   |"),
                Arguments.of(
                    "a delimiter row with more cells than the header",
                    "| a |\n|---|---|-‸--|",
                    "| ‸a   |\n| --- |",
                ),
                Arguments.of("outside a table", "plain‸ text", null),
                Arguments.of("in a fence", "```\n|a|\n|-|‸\n```", null),
            )
    }
}
