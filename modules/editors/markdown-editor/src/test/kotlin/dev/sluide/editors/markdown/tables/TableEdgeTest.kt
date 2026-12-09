package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markupediting.unmark
import javafx.scene.control.IndexRange
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

/** Edges of the line scanner: where a table ends, what opens a fence, how a row is split, which prefix is shared. */
class TableEdgeTest {
    private val table = "| a |\n| - |\n| 1 |"

    private fun summary(marked: String): String? {
        val (text, selection) = unmark(marked)
        val loc = tableAt(text, selection.end) ?: return null
        val t = loc.table
        return "h=${t.header.joinToString("|")} r=${t.rows.joinToString(";") { it.joinToString("|") }} " +
            "@${loc.row},${loc.column}"
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("followers")
    fun `a line under the table ends it or is a row`(
        line: String,
        isRow: Boolean,
    ) {
        val text = "$table\n$line"
        val loc = tableAt(text, 0)
        assertEquals(if (isRow) text else table, loc?.let { text.substring(it.start, it.end) })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fences")
    fun `reformatting leaves fenced tables alone`(
        name: String,
        text: String,
        expected: String?,
    ) {
        assertEquals(expected, reformatTables(text, null))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("splits")
    fun `splits a row into cells`(
        name: String,
        marked: String,
        expected: String?,
    ) {
        assertEquals(expected, summary(marked))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("prefixes")
    fun `shares the prefix of the header line`(
        name: String,
        text: String,
        prefix: String,
    ) {
        assertEquals(prefix, tableAt(text, 0)?.prefix)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ranges")
    fun `a range touching the table by one offset selects it`(
        name: String,
        from: Int,
        to: Int,
        changed: Boolean,
    ) {
        // the table is at offsets 3 until 10
        val text = "x\n\n|a|\n|-|\n\ny"
        val result = reformatTables(text, IndexRange(from, to))
        assertEquals(changed, result != null)
    }

    companion object {
        @JvmStatic
        fun followers(): Stream<Arguments> =
            Stream.of(
                Arguments.of("# heading", false),
                Arguments.of("###### six", false),
                Arguments.of("#", false),
                Arguments.of("####### seven", true),
                Arguments.of("#hash", true),
                Arguments.of("   ", false),
                Arguments.of("-", false),
                Arguments.of("- x", false),
                Arguments.of("+ x", false),
                Arguments.of("* x", false),
                Arguments.of("12. x", false),
                Arguments.of("3) x", false),
                Arguments.of("123456789. x", false),
                Arguments.of("1234567890. x", true),
                Arguments.of("1.x", true),
                Arguments.of("10 apples", true),
                Arguments.of("-x", true),
                Arguments.of("*x", true),
                Arguments.of("+", false),
                Arguments.of("1.", false),
                Arguments.of("***", false),
                Arguments.of("___", false),
                Arguments.of("* * *", false),
                Arguments.of("-- -", false),
                Arguments.of("_ _ _ _", false),
                Arguments.of("--", true),
                Arguments.of("**", true),
                Arguments.of("---x", true),
                Arguments.of("__x__", true),
                Arguments.of("~~~", false),
                Arguments.of("> quote", false),
                Arguments.of("plain", true),
                Arguments.of("123", true),
                Arguments.of(":) x", true),
                Arguments.of(". x", true),
                Arguments.of("10  x", true),
                Arguments.of("1.5 apples", true),
            )

        @JvmStatic
        fun fences(): Stream<Arguments> =
            Stream.of(
                Arguments.of("table after a closed fence", "```\nx\n```\n|a|\n|-|", "```\nx\n```\n| a   |\n| --- |"),
                Arguments.of(
                    "a longer fence is not closed by a shorter one",
                    "````\n```\n|a|\n|-|\n````\n|b|\n|-|",
                    "````\n```\n|a|\n|-|\n````\n| b   |\n| --- |",
                ),
                Arguments.of("tilde does not close backticks", "```\n|a|\n|-|\n~~~\n|b|\n|-|", null),
                Arguments.of("a closing fence has no text", "```\n|a|\n|-|\n``` x\n|b|\n|-|", null),
                Arguments.of(
                    "a longer fence closes",
                    "~~~\n|a|\n|-|\n~~~~\n|b|\n|-|",
                    "~~~\n|a|\n|-|\n~~~~\n| b   |\n| --- |",
                ),
                Arguments.of(
                    "trailing spaces close",
                    "```\n|a|\n|-|\n```   \n|b|\n|-|",
                    "```\n|a|\n|-|\n```   \n| b   |\n| --- |",
                ),
                Arguments.of("backtick in a backtick fence's info", "``` a`b\n|a|\n|-|", "``` a`b\n| a   |\n| --- |"),
                Arguments.of("backtick in a tilde fence's info", "~~~ a`b\n|a|\n|-|", null),
                Arguments.of("two backticks are no fence", "``\n|a|\n|-|", "``\n| a   |\n| --- |"),
                Arguments.of("two tildes are no fence", "~~\n|a|\n|-|", "~~\n| a   |\n| --- |"),
                Arguments.of("fence in a quote", "> ```\n> |a|\n> |-|", null),
                Arguments.of("fence in a list item", "- ```\n  |a|\n  |-|", null),
                Arguments.of("unclosed fence", "```\n|a|\n|-|\n\n|b|\n|-|", null),
                Arguments.of("fence on the last line", "|a|\n|-|\n```", "| a   |\n| --- |\n```"),
                Arguments.of(
                    "a dash line below a table is no front matter",
                    "x\n|a|\n|-|\n---\n",
                    "x\n| a   |\n| --- |\n---\n",
                ),
                Arguments.of(
                    "a fence below the first line",
                    "x\n```\n|a|\n|-|\n```\n|b|\n|-|",
                    "x\n```\n|a|\n|-|\n```\n| b   |\n| --- |",
                ),
                Arguments.of(
                    "a fence marker inside front matter opens nothing",
                    "---\n```\n---\n|a|\n|-|",
                    "---\n```\n---\n| a   |\n| --- |",
                ),
                Arguments.of("empty front matter", "---\n---\n|a|\n|-|", "---\n---\n| a   |\n| --- |"),
                Arguments.of("front matter closed by dots", "---\na | b\n|-|-|\n...\n", null),
                Arguments.of("front matter closer with trailing space", "---\na | b\n|-|-|\n--- \n", null),
                Arguments.of("front matter marker with trailing space", "--- \na | b\n|-|-|\n---\n", null),
                Arguments.of(
                    "front matter without closer is no front matter",
                    "---\n|a|\n|-|",
                    "---\n| a   |\n| --- |",
                ),
                Arguments.of(
                    "front matter only at the start",
                    "x\n---\na | b\n|-|-|\n---\n",
                    "x\n---\n| a   | b   |\n| --- | --- |\n---\n",
                ),
                Arguments.of("document starting with a blank line", "\n|a|\n|-|", "\n| a   |\n| --- |"),
            )

        @JvmStatic
        fun splits(): Stream<Arguments> =
            Stream.of(
                Arguments.of("trailing spaces after the last pipe", "| a |  \n| - |  \n| 1 |   ‸", "h=a r=1 @0,0"),
                Arguments.of("tab after the row", "| a |\t\n| - |\t\n| 1 |\t‸", "h=a r=1 @0,0"),
                Arguments.of("row without the last pipe", "| a | b |\n| - | - |\n| 1 | 2‸", "h=a|b r=1|2 @0,1"),
                Arguments.of("row without the first pipe", "| a | b |\n| - | - |\n1 | 2 |‸", "h=a|b r=1|2 @0,1"),
                Arguments.of("a row of one cell without its pipe", "| a |\n| - |\n1 |‸", "h=a r=1 @0,0"),
                Arguments.of("a one char row", "| a |\n| - |\nx‸\n", "h=a r=x @0,0"),
                Arguments.of("a row of one pipe ends the table", "| a |\n| - |\n|\n| 2‸ |", null),
                Arguments.of("pipes only below the caret line", "a‸\n|-|\n| 1 |", null),
                Arguments.of("a row of two pipes", "| a |\n| - |\n||‸", "h=a r= @0,0"),
                Arguments.of("a row of three pipes widens", "| a |\n| - |\n|||‸", "h=a| r=| @0,1"),
                Arguments.of("a row of a pipe and text", "| a |\n| - |\n| 1‸", "h=a r=1 @0,0"),
                Arguments.of("a row with no pipe", "| a |\n| - |\nplain‸", "h=a r=plain @0,0"),
                Arguments.of("caret before the pipe", "| a ‸| b |\n| - | - |", "h=a|b r= @-1,0"),
                Arguments.of("caret after the pipe", "| a |‸ b |\n| - | - |", "h=a|b r= @-1,1"),
                Arguments.of("caret before the table's text", "‸| a | b |\n| - | - |", "h=a|b r= @-1,0"),
                Arguments.of("caret behind the last cell", "| a | b |‸\n| - | - |", "h=a|b r= @-1,1"),
                Arguments.of("second body row", "| a |\n| - |\n| 1 |\n| 2‸ |", "h=a r=1;2 @1,0"),
                Arguments.of("header in a quote", "> | a | b |‸\n> | - | - |", "h=a|b r= @-1,1"),
                Arguments.of("three cells", "| a | b | c |\n| - | - | - |\n| 1 | 2‸ | 3 |", "h=a|b|c r=1|2|3 @0,1"),
                Arguments.of(
                    "a pipe after a double backslash is escaped too",
                    "| a\\\\| b |\n| - |",
                    "h=a\\\\| b r= @-1,0",
                ),
                Arguments.of(
                    "a pipe in a code span splits",
                    "| `a|b` | c |\n| - | - | - |\n| 1 | 2 | 3‸ |",
                    "h=`a|b`|c r=1|2|3 @0,2",
                ),
                Arguments.of("a backslash at the end", "| a |\n| - |\nx \\‸", "h=a r=x \\ @0,0"),
                Arguments.of("hyphen is no list marker before a pipe", "-| a |\n| - | - |", "h=-|a r= @-1,0"),
                Arguments.of("code span in the last row", "| a | b |\n| - | - |\n| `1|2`‸", "h=a|b r=`1|2` @0,1"),
                Arguments.of("backtick run at the very end", "| a |\n| - |\nx `‸", "h=a r=x ` @0,0"),
                Arguments.of("closed span at the very end", "| a |\n| - |\nx `y`‸", "h=a r=x `y` @0,0"),
                Arguments.of("delimiter ':' alone", "| a |\n| : |", null),
                Arguments.of("delimiter '::'", "| a |\n| :: |", null),
                Arguments.of("delimiter '-:-'", "| a |\n| -:- |", null),
                Arguments.of("delimiter with inner space", "| a |\n| - - |", null),
                Arguments.of("empty delimiter cell", "| a |\n| |", null),
                Arguments.of("delimiter cell with a letter after the colon", "| a |\n| :-:x |", null),
                Arguments.of("delimiter ':-'", "| a |\n| :- |", "h=a r= @-1,0"),
                Arguments.of("delimiter '-:'", "| a |\n| -: |", "h=a r= @-1,0"),
            )

        @JvmStatic
        fun prefixes(): Stream<Arguments> =
            Stream.of(
                Arguments.of("plus", "+ | a |\n  | - |", "  "),
                Arguments.of("star", "* | a |\n  | - |", "  "),
                Arguments.of("number with a paren", "10) | a |\n    | - |", "    "),
                Arguments.of("marker and three spaces", "-   | a |\n    | - |", "    "),
                Arguments.of("nine digits are a marker", "123456789. | a |\n           | - |", "           "),
                Arguments.of("ten digits are none", "1234567890. | a |\n| - | - |", ""),
                Arguments.of("nested quotes", "> > | a |\n> > | - |", "> > "),
                Arguments.of("quote without a space", ">| a |\n>| - |", ">"),
                Arguments.of("quote with two spaces", ">  | a |\n>  | - |", ">  "),
            )

        @JvmStatic
        fun ranges(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a range ending right before the table", 1, 2, false),
                Arguments.of("a range ending at the table's start", 1, 3, true),
                Arguments.of("a range starting at the table's end", 10, 12, true),
                Arguments.of("a range starting right behind the table", 11, 12, false),
            )
    }
}
