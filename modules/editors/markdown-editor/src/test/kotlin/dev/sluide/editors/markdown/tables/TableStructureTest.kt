package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class TableStructureTest {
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
    @MethodSource("rows")
    fun `inserts a row above or below`(
        name: String,
        marked: String,
        above: Boolean,
        expected: String,
    ) {
        assertEquals(expected, run(marked) { t, c -> insertRow(t, c, above) })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("columns")
    fun `inserts a column left or right`(
        name: String,
        marked: String,
        left: Boolean,
        expected: String,
    ) {
        assertEquals(expected, run(marked) { t, c -> insertColumn(t, c, left) })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("deletes")
    fun `deletes a row or a column, refusing the header, the delimiter row and the last column`(
        name: String,
        marked: String,
        row: Boolean,
        expected: String?,
    ) {
        assertEquals(expected, run(marked) { t, c -> if (row) deleteRow(t, c) else deleteColumn(t, c) })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("aligns")
    fun `sets the alignment of a column`(
        name: String,
        marked: String,
        alignment: Alignment?,
        expected: String,
    ) {
        assertEquals(expected, run(marked) { t, c -> alignColumn(t, c, alignment) })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sorts")
    fun `sorts the body rows by a column`(
        name: String,
        marked: String,
        descending: Boolean,
        expected: String,
    ) {
        assertEquals(expected, run(marked) { t, c -> sortByColumn(t, c, descending) })
    }

    @Test
    fun `a long table keeps the rows with equal or empty cells in their order`() {
        val body = (1..40).joinToString("\n") { "|${if (it % 3 == 0) "" else "k${it % 2}"}|$it|" }
        val (text, selection) = unmark("|v‸|n|\n|-|-|\n$body")
        val sorted = sortByColumn(text, selection.end, false).appliedTo(text)
        val rows = tableAt(unmark(sorted.orEmpty()).first, 0)?.table?.rows.orEmpty()
        val expected = (1..40).sortedWith(compareBy({ it % 3 == 0 }, { if (it % 3 == 0) 0 else it % 2 }))
        assertEquals(expected.map { it.toString() }, rows.map { it[1] })
    }

    @ParameterizedTest
    @MethodSource("outside")
    fun `outside a table the structure edits do nothing`(marked: String) {
        assertNull(run(marked) { t, c -> insertRow(t, c, true) })
        assertNull(run(marked) { t, c -> insertColumn(t, c, true) })
        assertNull(run(marked) { t, c -> deleteRow(t, c) })
        assertNull(run(marked) { t, c -> deleteColumn(t, c) })
        assertNull(run(marked) { t, c -> alignColumn(t, c, Alignment.LEFT) })
        assertNull(run(marked) { t, c -> sortByColumn(t, c, false) })
    }

    companion object {
        private const val SRC = "|a|b|\n|-|-|\n|1|2|\n|3|4|"
        private const val HEAD = "| a   | b   |\n| --- | --- |\n"

        @JvmStatic
        fun rows(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "below",
                    "|a|b|\n|-|-|\n|1|2‸|\n|3|4|",
                    false,
                    "$HEAD| 1   | 2   |\n|     | ‸    |\n| 3   | 4   |",
                ),
                Arguments.of(
                    "above",
                    "|a|b|\n|-|-|\n|1|2|\n|3‸|4|",
                    true,
                    "$HEAD| 1   | 2   |\n| ‸    |     |\n| 3   | 4   |",
                ),
                Arguments.of(
                    "above the header is the first body row",
                    "|a‸|b|\n|-|-|\n|1|2|\n|3|4|",
                    true,
                    "$HEAD| ‸    |     |\n| 1   | 2   |\n| 3   | 4   |",
                ),
                Arguments.of(
                    "below the header",
                    "|a|b‸|\n|-|-|\n|1|2|\n|3|4|",
                    false,
                    "$HEAD|     | ‸    |\n| 1   | 2   |\n| 3   | 4   |",
                ),
            )

        @JvmStatic
        fun columns(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "right",
                    "|a|b|\n|-|-|\n|1‸|2|",
                    false,
                    "| a   |     | b   |\n| --- | --- | --- |\n| 1   | ‸    | 2   |",
                ),
                Arguments.of(
                    "left",
                    "|a‸|b|\n|-|-|\n|1|2|",
                    true,
                    "| ‸    | a   | b   |\n| --- | --- | --- |\n|     | 1   | 2   |",
                ),
                Arguments.of(
                    "right of the middle column",
                    "|a|b|c|\n|-|-|-|\n|1|2‸|3|",
                    false,
                    "| a   | b   |     | c   |\n| --- | --- | --- | --- |\n| 1   | 2   | ‸    | 3   |",
                ),
                Arguments.of(
                    "left of the middle column",
                    "|a|b|c|\n|-|-|-|\n|1|2‸|3|",
                    true,
                    "| a   |     | b   | c   |\n| --- | --- | --- | --- |\n| 1   | ‸    | 2   | 3   |",
                ),
                Arguments.of(
                    "new column has no alignment",
                    "|a‸|b|\n|:-:|--:|",
                    false,
                    "|  a  | ‸    |   b |\n| :-: | --- | --: |",
                ),
            )

        @JvmStatic
        fun deletes(): Stream<Arguments> =
            Stream.of(
                Arguments.of("last row", "|a|b|\n|-|-|\n|1|2|\n|3|4‸|", true, "$HEAD| 1   | ‸2   |"),
                Arguments.of("first row", "|a|b|\n|-|-|\n|1‸|2|\n|3|4|", true, "$HEAD| ‸3   | 4   |"),
                Arguments.of(
                    "only row goes to the header",
                    "|a|b|\n|-|-|\n|1|2‸|",
                    true,
                    "| a   | ‸b   |\n| --- | --- |",
                ),
                Arguments.of(
                    "the prefixes of the other rows stay",
                    "|a|\n|-|\n  |1|\n   |2‸|\n    |3|",
                    true,
                    "| a   |\n| --- |\n  | 1   |\n   | ‸3   |",
                ),
                Arguments.of("header refused", "|a‸|b|\n|-|-|\n|1|2|", true, null),
                Arguments.of("delimiter row refused", "|a|b|\n|-‸|-|\n|1|2|", true, null),
                Arguments.of(
                    "middle column",
                    "|a|b|c|\n|-|-|-|\n|1|2‸|3|",
                    false,
                    "| a   | c   |\n| --- | --- |\n| 1   | ‸3   |",
                ),
                Arguments.of(
                    "the alignment goes with the column",
                    "|a‸|b|\n|:-:|--:|\n|1|2|",
                    false,
                    "| ‸b   |\n| --: |\n|   2 |".replace("| ‸b   |", "|   ‸b |"),
                ),
                Arguments.of(
                    "last of three columns",
                    "|a|b|c‸|\n|-|-|-|\n|1|2|3|",
                    false,
                    "| a   | ‸b   |\n| --- | --- |\n| 1   | 2   |",
                ),
                Arguments.of(
                    "middle row",
                    "|a|b|\n|-|-|\n|1|2|\n|3‸|4|\n|5|6|",
                    true,
                    "$HEAD| 1   | 2   |\n| ‸5   | 6   |",
                ),
                Arguments.of(
                    "first column",
                    "|a|b|\n|-|-|\n|1‸|2|\n|3|4|",
                    false,
                    "| b   |\n| --- |\n| ‸2   |\n| 4   |",
                ),
                Arguments.of("last column", "|a|b‸|\n|-|-|\n|1|2|", false, "| ‸a   |\n| --- |\n| 1   |"),
                Arguments.of("the only column refused", "|a‸|\n|-|\n|1|", false, null),
            )

        @JvmStatic
        fun aligns(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "right",
                    SRC.replace("|1|2|", "|1|2‸|"),
                    Alignment.RIGHT,
                    "| a   |   b |\n| --- | --: |\n| 1   |   ‸2 |\n| 3   |   4 |",
                ),
                Arguments.of(
                    "center",
                    "|a‸|b|\n|-|-|\n|1|2|",
                    Alignment.CENTER,
                    "|  a  | b   |\n| :-: | --- |\n|  1  | 2   |".replace("|  a", "|  ‸a"),
                ),
                Arguments.of("left", "|a‸|b|\n|-|-|", Alignment.LEFT, "| ‸a   | b   |\n| :-- | --- |"),
                Arguments.of(
                    "none removes the colons",
                    "|a|b‸|\n|-|--:|\n|1|2|",
                    null,
                    "| a   | ‸b   |\n| --- | --- |\n| 1   | 2   |",
                ),
            )

        @JvmStatic
        fun sorts(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "numbers ascending, empty last",
                    "|n|t|\n|-|-|\n|10‸|b|\n|2|B|\n||a|\n|1|c|",
                    false,
                    "| n   | t   |\n| --- | --- |\n| 1   | c   |\n| 2   | B   |\n| ‸10  | b   |\n|     | a   |",
                ),
                Arguments.of(
                    "numbers descending, empty still last",
                    "|n|t|\n|-|-|\n|10‸|b|\n|2|B|\n||a|\n|1|c|",
                    true,
                    "| n   | t   |\n| --- | --- |\n| ‸10  | b   |\n| 2   | B   |\n| 1   | c   |\n|     | a   |",
                ),
                Arguments.of(
                    "text ignores case and is stable",
                    "|n|t|\n|-|-|\n|10|b‸|\n|2|B|\n||a|\n|1|c|",
                    false,
                    "| n   | t   |\n| --- | --- |\n|     | a   |\n| 10  | ‸b   |\n| 2   | B   |\n| 1   | c   |",
                ),
                Arguments.of(
                    "empties and ties keep their order",
                    "|v|n|\n|-|-|\n||1|\n|b‸|2|\n||3|\n|a|4|\n|b|5|",
                    false,
                    "| v   | n   |\n| --- | --- |\n| a   | 4   |\n| ‸b   | 2   |\n| b   | 5   |\n|     | 1   |\n|     | 3   |",
                ),
                Arguments.of(
                    "equal numbers keep their order, exponents count",
                    "|v‸|n|\n|-|-|\n|1e3|a|\n|999|b|\n|2.50|c|\n|2.5|d|",
                    false,
                    "| ‸v    | n   |\n| ---- | --- |\n| 2.50 | c   |\n| 2.5  | d   |\n| 999  | b   |\n| 1e3  | a   |",
                ),
                Arguments.of(
                    "case is ignored and text goes before numbers when sorted down",
                    "|v‸|\n|-|\n|B|\n|a|\n|7|\n|c|",
                    true,
                    "| ‸v   |\n| --- |\n| c   |\n| B   |\n| a   |\n| 7   |",
                ),
                Arguments.of(
                    "numbers sort before text that sorts lower as a string",
                    "|v‸|\n|-|\n|(x)|\n|5|\n|~y|\n|-3|\n|#z|",
                    false,
                    "| ‸v   |\n| --- |\n| -3  |\n| 5   |\n| #z  |\n| (x) |\n| ~y  |",
                ),
                Arguments.of(
                    "many empties keep their order",
                    "|v|n|\n|-|-|\n||1|\n||2|\n|a|3|\n||4|\n|b‸|5|\n||6|",
                    true,
                    "| v   | n   |\n| --- | --- |\n| ‸b   | 5   |\n| a   | 3   |\n|     | 1   |\n|     | 2   |\n|     | 4   |\n|     | 6   |",
                ),
                Arguments.of(
                    "numbers before text",
                    "|v‸|\n|-|\n|x|\n|5|\n|a|\n|-3|\n||",
                    false,
                    "| ‸v   |\n| --- |\n| -3  |\n| 5   |\n| a   |\n| x   |\n|     |",
                ),
            )

        @JvmStatic
        fun outside(): Stream<String> = Stream.of("plain‸ text", "| a |\n| - |\n\n‸x")
    }
}
