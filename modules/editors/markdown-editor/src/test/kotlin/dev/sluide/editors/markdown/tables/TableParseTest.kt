package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markupediting.unmark
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.Duration
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TableParseTest {
    private fun summary(marked: String): String? {
        val (text, selection) = unmark(marked)
        val loc = tableAt(text, selection.end) ?: return null
        val t = loc.table
        val letters = t.alignments.joinToString("|") { it?.name?.take(1) ?: "-" }
        return "h=${t.header.joinToString("|")} a=$letters r=${t.rows.joinToString(";") { it.joinToString("|") }} " +
            "@${loc.row},${loc.column}"
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("recognised")
    fun `reads the table and the cell at the caret`(
        name: String,
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, summary(marked))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("notTables")
    fun `finds no table`(
        name: String,
        marked: String,
    ) {
        assertNull(summary(marked))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("extents")
    fun `knows where the table starts, ends and what prefix its lines share`(
        name: String,
        marked: String,
        tableText: String,
        prefix: String,
    ) {
        val (text, selection) = unmark(marked)
        val loc = tableAt(text, selection.end)
        assertEquals(tableText, loc?.let { text.substring(it.start, it.end) })
        assertEquals(prefix, loc?.prefix)
    }

    @Test
    fun `an offset outside the text finds no table`() {
        val text = "| a |\n| - |\n| 1 |"
        assertNull(tableAt(text, -1))
        assertNull(tableAt(text, text.length + 1))
    }

    @Test
    fun `tableAt grows linearly with the text`() {
        assertGrowsLinearly({ n -> "intro\n\n| a | b |\n| - | - |\n" + "| 1 | 2 |\n".repeat(n) }) { text ->
            assertNotNull(tableAt(text, text.length - 3))
        }
    }

    @Test
    fun `a line of 10000 pipes is no table and does not hang`() {
        val line = "|".repeat(10_000)
        assertTimeoutPreemptively(Duration.ofSeconds(10)) { assertNull(tableAt("$line\n$line", 5)) }
    }

    companion object {
        @JvmStatic
        fun recognised(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "last row far below the header",
                    "intro\n\n| a |\n| - |\n| 1 |\n| 2‸ |\n\nafter",
                    "h=a a=- r=1;2 @1,0",
                ),
                Arguments.of(
                    "header far above the rows",
                    "intro\n\n| a‸ |\n| - |\n| 1 |\n| 2 |\n\nafter",
                    "h=a a=- r=1;2 @-1,0",
                ),
                Arguments.of(
                    "rows without a pipe",
                    "| a |\n| - |\n| 1 |\nplain\nplain2‸",
                    "h=a a=- r=1;plain;plain2 @2,0",
                ),
                Arguments.of("outer pipes", "| a | b |\n| --- | --- |\n| 1 | 2‸ |", "h=a|b a=-|- r=1|2 @0,1"),
                Arguments.of("no outer pipes", "a | b\n--- | ---\n1 | 2‸", "h=a|b a=-|- r=1|2 @0,1"),
                Arguments.of(
                    "alignment colons",
                    "| a | b | c | d |\n| :-- | :-: | --: | --- |\n|‸x|y|z|w|",
                    "h=a|b|c|d a=L|C|R|- r=x|y|z|w @0,0",
                ),
                Arguments.of("quote", "> | a |\n> | - |\n> | 1‸ |", "h=a a=- r=1 @0,0"),
                Arguments.of(
                    "first cell in a quote",
                    "> | a | b |\n> | - | - |\n> | 1‸ | 2 |",
                    "h=a|b a=-|- r=1|2 @0,0",
                ),
                Arguments.of("list item", "- | a | b |\n  | - | - |\n  | 1 | 2‸ |", "h=a|b a=-|- r=1|2 @0,1"),
                Arguments.of("escaped pipe", "| a\\|b | c |\n| - | - |\n| 1 | 2‸ |", "h=a\\|b|c a=-|- r=1|2 @0,1"),
                Arguments.of(
                    "code span splits",
                    "| `a|b` | c |\n| - | - | - |\n| 1 | 2 | 3‸ |",
                    "h=`a|b`|c a=-|-|- r=1|2|3 @0,2",
                ),
                Arguments.of(
                    "double backtick span splits",
                    "| ``a|`b`` | c |\n| - | - | - |\n| 1 | 2 | 3‸ |",
                    "h=``a|`b``|c a=-|-|- r=1|2|3 @0,2",
                ),
                Arguments.of("unclosed backtick", "| `a | c |\n| - | - |\n| 1 | 2‸ |", "h=`a|c a=-|- r=1|2 @0,1"),
                Arguments.of("short row is padded", "| a | b |\n| - | - |\n| 1‸ |", "h=a|b a=-|- r=1| @0,0"),
                Arguments.of("long row widens the table", "| a |\n| - |\n| 1 | 2 | 3‸ |", "h=a|| a=-|-|- r=1|2|3 @0,2"),
                Arguments.of("delimiter row", "| a | b |\n|‸- | - |\n| 1 | 2 |", "h=a|b a=-|- r=1|2 @-2,0"),
                Arguments.of("header row", "| a | b ‸|\n| - | - |", "h=a|b a=-|- r= @-1,1"),
                Arguments.of("single column", "| a |\n| - |\n| 1‸ |", "h=a a=- r=1 @0,0"),
                Arguments.of("header of only pipes", "| |\n| - |\n|‸ |", "h= a=- r= @0,0"),
                Arguments.of("caret at the table's end", "| a |\n| - |\n| 1 |‸", "h=a a=- r=1 @0,0"),
                Arguments.of("rows after a paragraph line", "text\n| a |\n| - |\n| 1‸ |", "h=a a=- r=1 @0,0"),
                Arguments.of("table after front matter", "---\nk: v\n---\n\n| a |\n| - |\n| 1‸ |", "h=a a=- r=1 @0,0"),
            )

        @JvmStatic
        fun notTables(): Stream<Arguments> =
            Stream.of(
                Arguments.of("plain text", "just text‸"),
                Arguments.of("a pipe line before a table", "a | b‸\n\n| a |\n| - |"),
                Arguments.of("text before a table", "intro‸\n\n| a |\n| - |"),
                Arguments.of("text without pipe as header", "text\n| - |‸"),
                Arguments.of("a single pipe as header and delimiter", "|‸\n|"),
                Arguments.of("a fence's info with pipes as header", "``` a | b\n|-|-|‸\n```"),
                Arguments.of("no delimiter row", "| a | b |‸\nnot a delimiter\n| 1 | 2 |"),
                Arguments.of("delimiter cell count differs", "| a | b |\n| - |‸\n"),
                Arguments.of("delimiter-like line without header", "| - | - |‸\n| 1 | 2 |"),
                Arguments.of("delimiter without pipe is a setext heading", "| a |‸\n---\n| 1 |"),
                Arguments.of("backtick fence", "```\n| a | b |\n| - | - |\n| 1 | 2‸ |\n```"),
                Arguments.of("tilde fence", "~~~md\n| a | b |\n| - | - |\n| 1 | 2‸ |\n~~~"),
                Arguments.of("front matter", "---\na | b\n|-|-|‸\n---\n"),
                Arguments.of("after the table", "| a |\n| - |\n\nafter‸"),
                Arguments.of("blank line ends the table", "| a |\n| - |\n| 1 |\n\n| 2‸ |"),
                Arguments.of("delimiter with a letter", "| a |\n| -x- |‸\n| 1 |"),
                Arguments.of("different quote depth", "> | a |\n| - |‸\n| 1 |"),
            )

        @JvmStatic
        fun extents(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "quote",
                    "para\n\n> | a |\n> | - |\n> | 1‸ |\n\nafter",
                    "> | a |\n> | - |\n> | 1 |",
                    "> ",
                ),
                Arguments.of("list item", "- | a |\n  | - |\n  | 1‸ |", "- | a |\n  | - |\n  | 1 |", "  "),
                Arguments.of("numbered item", "1. | a |\n   | - |\n   | 1‸ |", "1. | a |\n   | - |\n   | 1 |", "   "),
                Arguments.of(
                    "quoted list item",
                    "> - | a |\n>   | - |\n>   | 1‸ |",
                    "> - | a |\n>   | - |\n>   | 1 |",
                    ">   ",
                ),
                Arguments.of("heading ends the table", "| a |\n| - |\n| 1‸ |\n# Head", "| a |\n| - |\n| 1 |", ""),
                Arguments.of("list item ends the table", "| a |\n| - |\n| 1‸ |\n- item", "| a |\n| - |\n| 1 |", ""),
                Arguments.of("thematic break ends the table", "| a |\n| - |\n| 1‸ |\n***", "| a |\n| - |\n| 1 |", ""),
                Arguments.of("fence ends the table", "| a |\n| - |\n| 1‸ |\n```\nx\n```", "| a |\n| - |\n| 1 |", ""),
                Arguments.of("quote ends the table", "| a |\n| - |\n| 1‸ |\n> q", "| a |\n| - |\n| 1 |", ""),
                Arguments.of(
                    "a plain line is a row (GFM)",
                    "| a |\n| - |\n| 1‸ |\nplain text",
                    "| a |\n| - |\n| 1 |\nplain text",
                    "",
                ),
                Arguments.of("indented", "  | a |\n  | - |\n  | 1‸ |", "  | a |\n  | - |\n  | 1 |", "  "),
            )
    }
}
