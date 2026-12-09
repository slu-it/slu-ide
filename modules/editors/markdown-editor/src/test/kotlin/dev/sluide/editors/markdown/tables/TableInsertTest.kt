package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

class TableInsertTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    fun `inserts a table on its own lines and selects the first header cell`(
        name: String,
        marked: String,
        rows: Int,
        columns: Int,
        expected: String,
    ) {
        val (text, selection) = unmark(marked)
        assertEquals(expected, newTable(text, selection.end, rows, columns).appliedTo(text))
    }

    companion object {
        private const val TWO =
            "| ⟨Column 1⟩ | Column 2 |\n| -------- | -------- |\n|          |          |"
        private const val ONE = "| Column 1 |\n| -------- |\n|          |"

        @JvmStatic
        fun cases(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "empty document",
                    "‸",
                    2,
                    2,
                    "| ⟨Column 1⟩ | Column 2 |\n| -------- | -------- |\n|          |          |\n|          |          |",
                ),
                Arguments.of("blank line between paragraphs", "para\n‸\nnext", 1, 1, "para\n\n${ONE.sel()}\n\nnext"),
                Arguments.of(
                    "after the caret's text line",
                    "para‸ text\nnext",
                    1,
                    1,
                    "para text\n\n${ONE.sel()}\n\nnext",
                ),
                Arguments.of("at the end of the document", "para‸", 1, 1, "para\n\n${ONE.sel()}"),
                Arguments.of("in a quote", "> quote‸", 1, 1, "> quote\n>\n${ONE.sel("> ")}"),
                Arguments.of("on a blank quote line", "> ‸", 1, 1, ONE.sel("> ")),
                Arguments.of("in a list item", "- item‸", 1, 1, "- item\n\n${ONE.sel("  ")}"),
                Arguments.of("on an empty list item", "- ‸", 1, 1, ONE.sel("- ", "  ")),
                Arguments.of(
                    "caret in a table inserts after the table",
                    "| a | b |\n|---|---|\n| 1 | 2 |\n| 3‸ | 4 |",
                    1,
                    1,
                    "| a | b |\n|---|---|\n| 1 | 2 |\n| 3 | 4 |\n\n${ONE.sel()}",
                ),
                Arguments.of(
                    "caret in a quoted table",
                    "> |a|\n> |-|\n> |1‸|\n\nafter",
                    1,
                    1,
                    "> |a|\n> |-|\n> |1|\n>\n${ONE.sel("> ")}\n\nafter",
                ),
                Arguments.of(
                    "caret in the first row of a table inserts after the table",
                    "| a | b |\n|---|---|\n| 1‸ | 2 |\n| 3 | 4 |",
                    1,
                    1,
                    "| a | b |\n|---|---|\n| 1 | 2 |\n| 3 | 4 |\n\n${ONE.sel()}",
                ),
                Arguments.of(
                    "caret in the header of a table",
                    "| a‸ | b |\n|---|---|\n| 1 | 2 |\n\nafter",
                    1,
                    1,
                    "| a | b |\n|---|---|\n| 1 | 2 |\n\n${ONE.sel()}\n\nafter",
                ),
                Arguments.of(
                    "after a list marker not at the start",
                    "x\n\n- item‸",
                    1,
                    1,
                    "x\n\n- item\n\n${ONE.sel("  ")}",
                ),
                Arguments.of("star item", "x\n* item‸", 1, 1, "x\n* item\n\n${ONE.sel("  ")}"),
                Arguments.of("plus item", "x\n+ item‸", 1, 1, "x\n+ item\n\n${ONE.sel("  ")}"),
                Arguments.of("numbered item", "x\n1. item‸", 1, 1, "x\n1. item\n\n${ONE.sel("   ")}"),
                Arguments.of("numbered item with a paren", "x\n12) item‸", 1, 1, "x\n12) item\n\n${ONE.sel("    ")}"),
                Arguments.of("list item in a quote", "x\n> - item‸", 1, 1, "x\n> - item\n>\n${ONE.sel(">   ")}"),
                Arguments.of("dash without a space", "x\n-item‸", 1, 1, "x\n-item\n\n${ONE.sel()}"),
                Arguments.of("digits without a dot", "x\n10 apples‸", 1, 1, "x\n10 apples\n\n${ONE.sel()}"),
                Arguments.of("dot without a space", "x\n1.item‸", 1, 1, "x\n1.item\n\n${ONE.sel()}"),
                Arguments.of("ten digits", "x\n1234567890. item‸", 1, 1, "x\n1234567890. item\n\n${ONE.sel()}"),
                Arguments.of(
                    "nine digits",
                    "x\n123456789. item‸",
                    1,
                    1,
                    "x\n123456789. item\n\n${ONE.sel("           ")}",
                ),
                Arguments.of("quote without a space", "x\n>q‸", 1, 1, "x\n>q\n>\n${ONE.sel(">")}"),
                Arguments.of("nested quotes", "x\n> > q‸", 1, 1, "x\n> > q\n> >\n${ONE.sel("> > ")}"),
                Arguments.of(
                    "a table in a document uses the prefix of its delimiter row",
                    "  |a|\n |-|\n   |1‸|",
                    1,
                    1,
                    "  |a|\n |-|\n   |1|\n\n${ONE.sel(" ")}",
                ),
                Arguments.of("digits only at the end", "x\n123‸", 1, 1, "x\n123\n\n${ONE.sel()}"),
                Arguments.of("dot first", "x\n. item‸", 1, 1, "x\n. item\n\n${ONE.sel()}"),
                Arguments.of("two spaces after digits", "x\n10  item‸", 1, 1, "x\n10  item\n\n${ONE.sel()}"),
                Arguments.of("empty list item followed by text", "-‸\nx", 1, 1, "${ONE.sel("- ", "  ")}\n\nx"),
                Arguments.of("empty list item at the end", "-‸", 1, 1, ONE.sel("- ", "  ")),
                Arguments.of("empty numbered item", "1.‸\nx", 1, 1, "${ONE.sel("1. ", "   ")}\n\nx"),
                Arguments.of("two digit item", "x\n10. item‸", 1, 1, "x\n10. item\n\n${ONE.sel("    ")}"),
                Arguments.of("colon before the paren", "x\n1:) item‸", 1, 1, "x\n1:) item\n\n${ONE.sel()}"),
                Arguments.of("blank line after a blank line", "a\n\n‸\nb", 1, 1, "a\n\n${ONE.sel()}\n\nb"),
                Arguments.of("blank line before a blank line", "a\n‸\n\nb", 1, 1, "a\n\n${ONE.sel()}\n\nb"),
                Arguments.of("blank line at the end after a blank line", "a\n\n‸", 1, 1, "a\n\n${ONE.sel()}"),
                Arguments.of("blank line at the start", "‸\nb", 1, 1, "${ONE.sel()}\n\nb"),
                Arguments.of("caret at the start of a text line", "x\n‸text\ny", 1, 1, "x\ntext\n\n${ONE.sel()}\n\ny"),
                Arguments.of("caret at the end of a text line", "x\ntext‸\n\ny", 1, 1, "x\ntext\n\n${ONE.sel()}\n\ny"),
                Arguments.of(
                    "on a line of spaces keeps its indentation",
                    "a\n  ‸\nb",
                    1,
                    1,
                    "a\n\n${ONE.sel("  ")}\n\nb",
                ),
                Arguments.of("two columns and no rows count as one row", "‸", 0, 2, TWO),
                Arguments.of("two rows and no columns count as one column", "‸", 2, 0, "${ONE.sel()}\n|          |"),
                Arguments.of("rows and columns below 1 count as 1", "‸", 0, 0, ONE.sel()),
                Arguments.of(
                    "ten columns",
                    "‸",
                    1,
                    10,
                    "| ⟨Column 1⟩ " + (2..9).joinToString("") { "| Column $it " } + "| Column 10 |\n" +
                        "| -------- " + "| -------- ".repeat(8) + "| --------- |\n" +
                        "|          " + "|          ".repeat(8) + "|           |",
                ),
            )

        private fun String.sel(
            first: String = "",
            rest: String = first,
        ): String {
            val lines = split("\n")
            val marked = lines[0].replaceFirst("Column 1", "⟨Column 1⟩")
            return (listOf(first + marked) + lines.drop(1).map { rest + it }).joinToString("\n")
        }
    }
}
