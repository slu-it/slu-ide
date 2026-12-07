package dev.sluide.editors.markdown.tables

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

class TableFormatTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("tables")
    fun `pads the columns by display width and aligns the cell text`(
        name: String,
        text: String,
        expected: String,
    ) {
        val table = tableAt(text, 0)?.table
        assertEquals(expected, table?.let { formatTable(it).joinToString("\n") })
    }

    @Test
    fun `fills up cells and alignments a table lacks`() {
        val ragged = MarkdownTable(listOf("a", "b"), listOf(Alignment.RIGHT), listOf(listOf("1")))
        assertEquals(listOf("|   a | b   |", "| --: | --- |", "|   1 |     |"), formatTable(ragged))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("widths")
    fun `counts the display width of a text`(
        name: String,
        text: String,
        width: Int,
    ) {
        assertEquals(width, displayWidth(text))
    }

    companion object {
        @JvmStatic
        fun tables(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "unformatted",
                    "|a|b|\n|-|-|\n|longer|x|",
                    "| a      | b   |\n| ------ | --- |\n| longer | x   |",
                ),
                Arguments.of(
                    "alignments",
                    "|l|c|r|n|\n|:-|:-:|-:|-|\n|1|2|3|4|",
                    "| l   |  c  |   r | n   |\n| :-- | :-: | --: | --- |\n| 1   |  2  |   3 | 4   |",
                ),
                Arguments.of(
                    "centered with an odd gap puts the extra space right",
                    "|abcde|\n|:-:|\n|ab|",
                    "| abcde |\n| :---: |\n|  ab   |",
                ),
                Arguments.of(
                    "wide CJK",
                    "|名前|b|\n|-|-|\n|ab|漢字かな|",
                    "| 名前 | b        |\n| ---- | -------- |\n| ab   | 漢字かな |",
                ),
                Arguments.of("emoji", "|😀|b|\n|-|-|\n|ab|c|", "| 😀  | b   |\n| --- | --- |\n| ab  | c   |"),
                Arguments.of(
                    "combining accent",
                    "|é|b|\n|-|-|\n|abc|c|",
                    "| é   | b   |\n| --- | --- |\n| abc | c   |",
                ),
                Arguments.of(
                    "escaped pipe stays escaped",
                    "|a\\|b|c|\n|-|-|\n|1|2|",
                    "| a\\|b | c   |\n| ---- | --- |\n| 1    | 2   |",
                ),
                Arguments.of("ragged row widens", "|a|\n|-|\n|1|2|", "| a   |     |\n| --- | --- |\n| 1   | 2   |"),
                Arguments.of("the header is the widest", "|header|\n|-|\n|a|", "| header |\n| ------ |\n| a      |"),
                Arguments.of("empty header", "| |\n| - |\n| |", "|     |\n| --- |\n|     |"),
            )

        @JvmStatic
        fun widths(): Stream<Arguments> =
            Stream.of(
                Arguments.of("empty", "", 0),
                Arguments.of("ASCII", "abc", 3),
                Arguments.of("CJK ideograph", "漢", 2),
                Arguments.of("Hangul", "한", 2),
                Arguments.of("emoji", "😀", 2),
                Arguments.of("fullwidth letter", "Ａ", 2),
                Arguments.of("halfwidth katakana", "ｱ", 1),
                Arguments.of("combining accent", "é", 1),
                Arguments.of("emoji presentation selector widens", "❤️", 2),
                Arguments.of("keycap", "1️⃣", 2),
                Arguments.of("zero width space", "​", 0),
                Arguments.of("zero width joiner", "a‍b", 2),
                Arguments.of("ideographic space", "　", 2),
                Arguments.of("selector without a base", "️", 0),
            )
    }
}
