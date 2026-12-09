package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TableNavigationTest {
    /** Runs [action]; the same action in a document around the table must give the same result around it. */
    private fun run(
        marked: String,
        action: (String, Int) -> TextChange?,
    ): String? {
        val (text, selection) = unmark(marked)
        val bare = action(text, selection.end).appliedTo(text)
        val wrapped = unmark("intro\n\n$marked\n\nafter")
        val inDocument = action(wrapped.first, wrapped.second.end).appliedTo(wrapped.first)
        assertEquals(bare?.let { "intro\n\n$it\n\nafter" }, inDocument)
        return bare
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tab")
    fun `Tab moves to the next cell and formats`(
        name: String,
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, run(marked, ::nextCell))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("shiftTab")
    fun `Shift+Tab moves to the previous cell and formats`(
        name: String,
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, run(marked, ::previousCell))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("enter")
    fun `Enter adds a row below and moves into it`(
        name: String,
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, run(marked, ::addRowBelow))
    }

    @ParameterizedTest
    @MethodSource("outside")
    fun `outside a table there is nothing to do`(marked: String) {
        assertNull(run(marked, ::nextCell))
        assertNull(run(marked, ::previousCell))
        assertNull(run(marked, ::addRowBelow))
    }

    @org.junit.jupiter.api.Test
    fun `a table that is formatted already needs no edit`() {
        val text = "| a   | b   |\n| --- | --- |\n| 1   | 2   |"
        val change = previousCell(text, text.indexOf('a'))
        assertEquals(emptyList(), change?.edits)
        assertEquals("| ⟨a⟩   | b   |\n| --- | --- |\n| 1   | 2   |", change.appliedTo(text))
        val inDocument = "intro\n\n$text\n\nafter"
        assertEquals(emptyList(), previousCell(inDocument, inDocument.indexOf('a', 8))?.edits)
    }

    companion object {
        private const val HEAD = "| a   | b   |\n| --- | --- |\n"

        @JvmStatic
        fun tab(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "header to header",
                    "|a‸|b|\n|-|-|\n|1|2|",
                    "| a   | ⟨b⟩   |\n| --- | --- |\n| 1   | 2   |",
                ),
                Arguments.of("header end to first row", "|a|b‸|\n|-|-|\n|1|2|", "$HEAD| ⟨1⟩   | 2   |"),
                Arguments.of(
                    "from the delimiter row like the header",
                    "|a|b|\n|‸-|-|\n|1|2|",
                    "| a   | ⟨b⟩   |\n| --- | --- |\n| 1   | 2   |",
                ),
                Arguments.of(
                    "row end to the next row",
                    "|a|b|\n|-|-|\n|1|2‸|\n|3|4|",
                    "$HEAD| 1   | 2   |\n| ⟨3⟩   | 4   |",
                ),
                Arguments.of("last cell appends a row", "|a|b|\n|-|-|\n|1|2‸|", "$HEAD| 1   | 2   |\n| ‸    |     |"),
                Arguments.of("header only table appends a row", "|a|b‸|\n|-|-|", "$HEAD| ‸    |     |"),
                Arguments.of("empty target cell gets the caret", "|a|b‸|\n|-|-|\n||2|", "$HEAD| ‸    | 2   |"),
                Arguments.of(
                    "middle column",
                    "|a|b‸|c|\n|-|-|-|\n|1|2|3|",
                    "| a   | b   | ⟨c⟩   |\n| --- | --- | --- |\n| 1   | 2   | 3   |",
                ),
                Arguments.of(
                    "into an empty cell of a right aligned column",
                    "|a|b|\n|-|--:|\n|1‸||",
                    "| a   |   b |\n| --- | --: |\n| 1   | ‸    |",
                ),
                Arguments.of(
                    "into an empty cell of a centered column",
                    "|a|b|\n|-|:-:|\n|1‸||",
                    "| a   |  b  |\n| --- | :-: |\n| 1   | ‸    |",
                ),
                Arguments.of(
                    "into a right aligned text",
                    "|a‸|b|\n|-|--:|\n|1|2|",
                    "| a   |   ⟨b⟩ |\n| --- | --: |\n| 1   |   2 |",
                ),
                Arguments.of(
                    "header marker of a list item is kept",
                    "- |a|b‸|\n  |-|-|\n  |1|2|",
                    "- | a   | b   |\n  | --- | --- |\n  | ⟨1⟩   | 2   |",
                ),
                Arguments.of(
                    "in a quote",
                    "> |a|b‸|\n> |-|-|\n> |1|2|",
                    "> | a   | b   |\n> | --- | --- |\n> | ⟨1⟩   | 2   |",
                ),
            )

        @JvmStatic
        fun shiftTab(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "header to header",
                    "|a|b‸|\n|-|-|\n|1|2|",
                    "| ⟨a⟩   | b   |\n| --- | --- |\n| 1   | 2   |",
                ),
                Arguments.of(
                    "first row to header end",
                    "|a|b|\n|-|-|\n|1‸|2|",
                    "| a   | ⟨b⟩   |\n| --- | --- |\n| 1   | 2   |",
                ),
                Arguments.of(
                    "first header cell stays",
                    "|a‸|b|\n|-|-|\n|1|2|",
                    "| ⟨a⟩   | b   |\n| --- | --- |\n| 1   | 2   |",
                ),
                Arguments.of(
                    "middle column",
                    "|a|b|c|\n|-|-|-|\n|1|2‸|3|",
                    "| a   | b   | c   |\n| --- | --- | --- |\n| ⟨1⟩   | 2   | 3   |",
                ),
                Arguments.of(
                    "row start to the row above",
                    "|a|b|\n|-|-|\n|1|2|\n|3‸|4|",
                    "$HEAD| 1   | ⟨2⟩   |\n| 3   | 4   |",
                ),
            )

        @JvmStatic
        fun enter(): Stream<Arguments> =
            Stream.of(
                Arguments.of("on the header", "|a‸|b|\n|-|-|\n|1|2|", "$HEAD| ‸    |     |\n| 1   | 2   |"),
                Arguments.of(
                    "on a row",
                    "|a|b|\n|-|-|\n|1|2‸|\n|3|4|",
                    "$HEAD| 1   | 2   |\n|     | ‸    |\n| 3   | 4   |",
                ),
                Arguments.of(
                    "the new row takes the header's prefix",
                    "  |a‸|\n |-|\n   |1|",
                    "  | a   |\n | --- |\n  | ‸    |\n   | 1   |",
                ),
                Arguments.of(
                    "the new row of a list item takes the delimiter row's prefix",
                    "- |a‸|\n  |-|\n  |1|",
                    "- | a   |\n  | --- |\n  | ‸    |\n  | 1   |",
                ),
                Arguments.of(
                    "the new row takes the prefix of the row above",
                    "> |a|\n> |-|\n>   |1‸|\n> |2|",
                    "> | a   |\n> | --- |\n>   | 1   |\n>   | ‸    |\n> | 2   |",
                ),
                Arguments.of(
                    "a tab prefix of the header is no list marker",
                    "- x\n\n\t|a‸|\n  |-|\n  |1|",
                    "- x\n\n\t| a   |\n  | --- |\n\t| ‸    |\n  | 1   |",
                ),
                Arguments.of(
                    "a quote prefix of the header is no list marker",
                    "> |a‸|\n>  |-|\n>  |1|",
                    "> | a   |\n>  | --- |\n> | ‸    |\n>  | 1   |",
                ),
                Arguments.of("on the delimiter row", "|a|b|\n|-‸|-|\n|1|2|", "$HEAD| ‸    |     |\n| 1   | 2   |"),
            )

        @JvmStatic
        fun outside(): Stream<String> = Stream.of("plain‸ text", "| a |\n| - |\n\n‸x", "```\n|a|\n|-|‸\n```")
    }
}
