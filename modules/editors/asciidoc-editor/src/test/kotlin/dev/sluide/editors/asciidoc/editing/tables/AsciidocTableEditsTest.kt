package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The structural edits of AsciiDoc tables: each writes the normalised form with the caret in a cell. */
class AsciidocTableEditsTest {
    private fun run(
        marked: String,
        action: (String, Int) -> TextChange?,
    ): String? {
        val (text, selection) = unmark(marked)
        val bare = action(text, selection.end).appliedTo(text)
        val wrapped = unmark("intro\n\n$marked\n\nafter")
        val inDocument = action(wrapped.first, wrapped.second.end).appliedTo(wrapped.first)
        assertEquals(bare?.let { "intro\n\n$it\n\nafter" }, inDocument, "the same table inside a document")
        return bare
    }

    @Test
    fun `sorting thirty-two rows keeps the empty cells in their order, as a merge of runs needs`() {
        val rows =
            (0 until 32).map { i ->
                (
                    if (i % 4 == 3) {
                        ""
                    } else if (i < 16) {
                        "a$i"
                    } else {
                        "b$i"
                    }
                ) to "r$i"
            }
        val text = "[%noheader,cols=\"2*\"]\n|===\n" + rows.joinToString("\n\n") { (a, b) -> "| $a\n| $b" } + "\n|==="

        val sorted = sortByColumn(text, text.indexOf("a0") + 1, descending = false).appliedTo(text)!!

        val expected =
            rows.filter { it.first.isNotEmpty() }.sortedBy { it.first }.map { it.second } +
                rows.filter { it.first.isEmpty() }.map { it.second }
        assertEquals(expected, scanAsciidocTables(sorted).single().rows.map { it[1].text })
    }

    @Test
    fun `sorting compares an a cell's text without its leading line break`() {
        val text = "[%noheader,cols=\"2*\"]\n|===\na|\nb\n| 1\n\na| a\n| 2\n|==="

        val sorted = sortByColumn(text, text.indexOf("b"), descending = false).appliedTo(text)!!

        assertEquals(listOf("2", "1"), scanAsciidocTables(sorted).single().rows.map { it[1].text })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("edits")
    fun `an edit writes the normalised table with the caret in its cell`(
        name: String,
        marked: String,
        action: (String, Int) -> TextChange?,
        expected: String,
    ) {
        assertEquals(expected, run(marked, action))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refused")
    fun `an edit leaves what it cannot do as it is`(
        name: String,
        marked: String,
        action: (String, Int) -> TextChange?,
    ) {
        assertNull(run(marked, action))
    }

    @Test
    fun `a table the edits write is found again as the same table`() {
        val (text, selection) = unmark("[cols=\"2*\"]\n|===\n| a\n| b‸\n\n| c\n| d\n|===")
        val written = insertRow(text, selection.end, above = false).appliedTo(text)!!

        val table = scanAsciidocTables(unmark(written).first).single()

        assertEquals(listOf("a", "b", "", "", "c", "d"), table.cells.map { it.text })
        assertEquals(2, table.columns)
    }

    companion object {
        private const val HEADER_TABLE = "[%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|==="

        private fun case(
            name: String,
            marked: String,
            action: (String, Int) -> TextChange?,
            expected: String,
        ): Arguments = Arguments.of(name, marked, action, expected)

        private fun refusal(
            name: String,
            marked: String,
            action: (String, Int) -> TextChange?,
        ): Arguments = Arguments.of(name, marked, action)

        @JvmStatic
        fun edits(): Stream<Arguments> =
            Stream.of(
                case(
                    "Insert Row Below",
                    "[cols=\"2*\"]\n|===\n| a\n| b‸\n\n| c\n| d\n|===",
                    { t, c -> insertRow(t, c, above = false) },
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| \n| ‸\n\n| c\n| d\n|===",
                ),
                case(
                    "Insert Row Above a body row",
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸c\n| d\n|===",
                    { t, c -> insertRow(t, c, above = true) },
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸\n| \n\n| c\n| d\n|===",
                ),
                case(
                    "Insert Row Below the header",
                    HEADER_TABLE,
                    { t, c -> insertRow(t, c, above = false) },
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸\n| \n\n| c\n| d\n|===",
                ),
                case(
                    "Insert Column Right updates an N* cols",
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                    { t, c -> insertColumn(t, c, left = false) },
                    "[cols=\"3*\"]\n|===\n| a\n| ‸\n| b\n\n| c\n| \n| d\n|===",
                ),
                case(
                    "Insert Column Left adds a 1 at its place of a cols list",
                    "[cols=\"2,3\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                    { t, c -> insertColumn(t, c, left = true) },
                    "[cols=\"1,2,3\"]\n|===\n| ‸\n| a\n| b\n\n| \n| c\n| d\n|===",
                ),
                case(
                    "Insert Column of a row per line table with an implicit header writes cols and the header",
                    "|===\n| a‸ | b\n\n| c | d\n|===",
                    { t, c -> insertColumn(t, c, left = false) },
                    "[%header,cols=\"3*\"]\n|===\n| a\n| ‸\n| b\n\n| c\n| \n| d\n|===",
                ),
                case(
                    "Delete Column updates a cols list",
                    "[cols=\"1,2,3\"]\n|===\n| a\n| b‸\n| c\n\n| d\n| e\n| f\n|===",
                    ::deleteColumn,
                    "[cols=\"1,3\"]\n|===\n| a\n| ‸c\n\n| d\n| f\n|===",
                ),
                case(
                    "Delete Column in the last column puts the caret into the new last one",
                    "[cols=\"2*\"]\n|===\n| a\n| b‸\n\n| c\n| d\n|===",
                    ::deleteColumn,
                    "[%noheader,cols=\"1*\"]\n|===\n| ‸a\n\n| c\n|===",
                ),
                case(
                    "Delete Row",
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸c\n| d\n\n| e\n| f\n|===",
                    ::deleteRow,
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸e\n| f\n|===",
                ),
                case(
                    "Delete Row of the last row puts the caret into the row before",
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d‸\n|===",
                    ::deleteRow,
                    "[cols=\"2*\"]\n|===\n| a\n| ‸b\n|===",
                ),
                case(
                    "Sort ascending keeps the header, numbers come first, then text ignoring case, empty cells last",
                    "[%header,cols=\"2*\"]\n|===\n| h1‸\n| h2\n\n| b\n| 1\n\n| \n| 2\n\n| 10\n| 3\n\n| B2\n| 4\n\n| 9\n| 5\n|===",
                    { t, c -> sortByColumn(t, c, descending = false) },
                    "[%header,cols=\"2*\"]\n|===\n| h1‸\n| h2\n\n| 9\n| 5\n\n| 10\n| 3\n\n| b\n| 1\n\n| B2\n| 4\n\n| \n| 2\n|===",
                ),
                case(
                    "Sort descending moves the caret with its row",
                    "[cols=\"2*\"]\n|===\n| a\n| 1\n\n| b‸x\n| 2\n\n| c\n| 3\n|===",
                    { t, c -> sortByColumn(t, c, descending = true) },
                    "[cols=\"2*\"]\n|===\n| c\n| 3\n\n| b‸x\n| 2\n\n| a\n| 1\n|===",
                ),
                case(
                    "Format Table writes a row per line table as a cell per line, keeping the caret in its text",
                    "|===\n| a | b\n\n| cc | d‸d\n|===",
                    ::formatTable,
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| cc\n| d‸d\n|===",
                ),
                case(
                    "Format Table keeps a cell's text, escaped pipes and continuation lines",
                    "[cols=\"2*\"]\n|===\n| x \\| y‸\n| first\n  second\n\n|   p   | q\n|===",
                    ::formatTable,
                    "[cols=\"2*\"]\n|===\n| x \\| y‸\n| first\n  second\n\n| p\n| q\n|===",
                ),
                case(
                    "Format Table keeps the title and other attributes and a cell spec",
                    ".Title\n[width=\"50%\",cols=\"1,2\"]\n|===\n|a  a|‸b\n|===",
                    ::formatTable,
                    ".Title\n[width=\"50%\",cols=\"1,2\"]\n|===\n| a\na| ‸b\n|===",
                ),
                case(
                    "Enter adds a row below and puts the caret in its first cell",
                    "[cols=\"2*\"]\n|===\n| a\n| b‸\n\n| c\n| d\n|===",
                    ::addRowBelow,
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸\n| \n\n| c\n| d\n|===",
                ),
                case(
                    "Insert Row Below keeps the implicit header as an option",
                    "|===\n| a‸ | b\n\n| c | d\n|===",
                    { t, c -> insertRow(t, c, above = false) },
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸\n| \n\n| c\n| d\n|===",
                ),
                case(
                    "Insert Row Above the first row of a table without a header",
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                    { t, c -> insertRow(t, c, above = true) },
                    "[cols=\"2*\"]\n|===\n| ‸\n| \n\n| a\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "Delete Row keeps the implicit header as an option",
                    "|===\n| a | b\n\n| c‸ | d\n\n| e | f\n|===",
                    ::deleteRow,
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸e\n| f\n|===",
                ),
                case(
                    "Delete Row of the first row of a table without a header",
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                    ::deleteRow,
                    "[cols=\"2*\"]\n|===\n| ‸c\n| d\n|===",
                ),
                case(
                    "Delete Column keeps the implicit header as an option and the caret in its place",
                    "|===\n| a | b | c‸\n\n| d | e | f\n|===",
                    ::deleteColumn,
                    "[%header,cols=\"2*\"]\n|===\n| a\n| ‸b\n\n| d\n| e\n|===",
                ),
                case(
                    "Delete Column in the first of three columns",
                    "[cols=\"3*\"]\n|===\n| a‸\n| b\n| c\n|===",
                    ::deleteColumn,
                    "[cols=\"2*\"]\n|===\n| ‸b\n| c\n|===",
                ),
                case(
                    "Insert Column Right of the last column of a cols list, and an empty entry becomes 1",
                    "[cols=\"2a,,3\"]\n|===\n| a\n| b\n| c‸\n|===",
                    { t, c -> insertColumn(t, c, left = false) },
                    "[cols=\"2a,1,3,1\"]\n|===\n| a\n| b\n| c\n| ‸\n|===",
                ),
                case(
                    "Insert Column updates the cols of the attribute line that has it",
                    ".Title\n[%autowidth]\n[cols=\"1,2\"]\n|===\n| a‸\n| b\n|===",
                    { t, c -> insertColumn(t, c, left = false) },
                    ".Title\n[%autowidth]\n[cols=\"1,1,2\"]\n|===\n| a\n| ‸\n| b\n|===",
                ),
                case(
                    "Format Table adds the header to a style attribute line",
                    "[#id.role]\n|===\n| a‸ | b\n\n| c | d\n|===",
                    ::formatTable,
                    "[#id.role%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "Format Table adds the header after an option",
                    "[%autowidth]\n|===\n| a‸ | b\n\n| c | d\n|===",
                    ::formatTable,
                    "[%autowidth%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "Format Table adds the header in front of named attributes",
                    "[width=50%]\n|===\n| a‸ | b\n\n| c | d\n|===",
                    ::formatTable,
                    "[%header,width=50%,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "Format Table makes its own attribute line next to an anchor",
                    "[[anchor]]\n|===\n| a‸ | b\n\n| c | d\n|===",
                    ::formatTable,
                    "[[anchor]]\n[%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "Sort ascending puts numbers before text and sorts them as numbers",
                    "[%noheader,cols=\"1*\"]\n|===\n| b‸\n\n| 10\n\n| 9\n\n| a\n\n| -1\n|===",
                    { t, c -> sortByColumn(t, c, descending = false) },
                    "[%noheader,cols=\"1*\"]\n|===\n| -1\n\n| 9\n\n| 10\n\n| a\n\n| b‸\n|===",
                ),
                case(
                    "Sort descending puts text first, numbers behind it, empty cells last",
                    "[%noheader,cols=\"1*\"]\n|===\n| 10‸\n\n| b\n\n| 9\n\n| \n\n| a\n|===",
                    { t, c -> sortByColumn(t, c, descending = true) },
                    "[%noheader,cols=\"1*\"]\n|===\n| b\n\n| a\n\n| 10‸\n\n| 9\n\n| \n|===",
                ),
                case(
                    "Sort by the second column moves the caret with its row below the header",
                    "[%header,cols=\"2*\"]\n|===\n| h1\n| h2\n\n| x\n| 2‸\n\n| y\n| 1\n|===",
                    { t, c -> sortByColumn(t, c, descending = false) },
                    "[%header,cols=\"2*\"]\n|===\n| h1\n| h2\n\n| y\n| 1\n\n| x\n| 2‸\n|===",
                ),
                case(
                    "Sort of an implicit header table keeps the header",
                    "|===\n| a | b\n\n| y‸ | 1\n\n| x | 2\n|===",
                    { t, c -> sortByColumn(t, c, descending = false) },
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| x\n| 2\n\n| y‸\n| 1\n|===",
                ),
                case(
                    "Enter in a table with an implicit header keeps the header as an option",
                    "|===\n| a | b‸\n\n| c | d\n|===",
                    ::addRowBelow,
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸\n| \n\n| c\n| d\n|===",
                ),
                case(
                    "Insert Row Above a body row of a table with a header",
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| c‸\n| d\n|===",
                    { t, c -> insertRow(t, c, above = true) },
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸\n| \n\n| c\n| d\n|===",
                ),
                case(
                    "Format Table gives a table without attribute lines its cols",
                    "|===\n| a‸\n| b\n|===",
                    ::formatTable,
                    "[%noheader,cols=\"1*\"]\n|===\n| a‸\n\n| b\n|===",
                ),
                case(
                    "Format Table gives a one-column table with a cols number its star",
                    "[%noheader,cols=\"1\"]\n|===\n| a‸\n| b\n|===",
                    ::formatTable,
                    "[%noheader,cols=\"1\"]\n|===\n| a‸\n\n| b\n|===",
                ),
                case(
                    "Insert Column on a cols number counts the new column",
                    "[cols=\"2\"]\n|===\n| a‸\n| b\n|===",
                    { t, c -> insertColumn(t, c, left = false) },
                    "[cols=\"3*\"]\n|===\n| a\n| ‸\n| b\n|===",
                ),
                case(
                    "Format Table gives a table under a title its attribute line",
                    ".Title\n|===\n| a‸ | b\n\n| c | d\n|===",
                    ::formatTable,
                    ".Title\n[%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "Format Table gives a table with no attribute line and no header a bracket line of its cols",
                    "|===\n| a‸ | b\n| c | d\n|===",
                    ::formatTable,
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "Format Table replaces a cols that gives no column by the counted ones",
                    "[cols=\"0*\"]\n|===\n| a‸ | b\n|===",
                    ::formatTable,
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n|===",
                ),
                case(
                    "Format Table replaces a blank cols by the counted ones",
                    "[cols=\"\"]\n|===\n| a‸ | b\n|===",
                    ::formatTable,
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n|===",
                ),
                case(
                    "Format Table keeps a one-column table with a header as it is",
                    "[%header,cols=\"1*\"]\n|===\n| a‸\n\n| b\n\n| c\n|===",
                    ::formatTable,
                    "[%header,cols=\"1*\"]\n|===\n| a‸\n\n| b\n\n| c\n|===",
                ),
                case(
                    "Format Table adds cols behind the other attributes of its bracket line",
                    "[%header]\n|===\n| a‸ | b\n\n| c | d\n|===",
                    ::formatTable,
                    "[%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "Format Table writes an a cell whose text starts on the next line with the separator alone",
                    "[cols=\"2*\"]\n|===\na|\n  * it‸em\n| b\n|===",
                    ::formatTable,
                    "[cols=\"2*\"]\n|===\na|\n  * it‸em\n| b\n|===",
                ),
                case(
                    "Sort ascending keeps numbers that compare as smaller in order",
                    "[%noheader,cols=\"1*\"]\n|===\n| 1‸\n\n| 2\n\n| 10\n|===",
                    { t, c -> sortByColumn(t, c, descending = false) },
                    "[%noheader,cols=\"1*\"]\n|===\n| 1‸\n\n| 2\n\n| 10\n|===",
                ),
                case(
                    "Sort ascending puts empty cells last in a second column",
                    "[%noheader,cols=\"2*\"]\n|===\n| ‸\n| 1\n\n| b\n| 2\n\n| \n| 3\n\n| a\n| 4\n|===",
                    { t, c -> sortByColumn(t, c, descending = false) },
                    "[%noheader,cols=\"2*\"]\n|===\n| a\n| 4\n\n| b\n| 2\n\n| ‸\n| 1\n\n| \n| 3\n|===",
                ),
                case(
                    "Sort puts a number before text that sorts ahead of digits",
                    "[%noheader,cols=\"1*\"]\n|===\n| #x‸\n\n| 5\n\n| !y\n|===",
                    { t, c -> sortByColumn(t, c, descending = false) },
                    "[%noheader,cols=\"1*\"]\n|===\n| 5\n\n| !y\n\n| #x‸\n|===",
                ),
                case(
                    "Sort keeps empty cells together at the end in both directions",
                    "[%noheader,cols=\"1*\"]\n|===\n| \n\n| b‸\n\n| \n\n| a\n|===",
                    { t, c -> sortByColumn(t, c, descending = false) },
                    "[%noheader,cols=\"1*\"]\n|===\n| a\n\n| b‸\n\n| \n\n| \n|===",
                ),
                case(
                    "Sort descending with several empty cells",
                    "[%noheader,cols=\"1*\"]\n|===\n| \n\n| b‸\n\n| \n\n| a\n|===",
                    { t, c -> sortByColumn(t, c, descending = true) },
                    "[%noheader,cols=\"1*\"]\n|===\n| b‸\n\n| a\n\n| \n\n| \n|===",
                ),
                case(
                    "Format Table puts a blank line between the rows of a table that has none",
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n| c\n| d\n|===",
                    ::formatTable,
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                ),
            )

        @JvmStatic
        fun refused(): Stream<Arguments> =
            Stream.of(
                refusal("Insert Row Above the header", HEADER_TABLE) { t, c -> insertRow(t, c, above = true) },
                refusal("Delete Row of the header", HEADER_TABLE, ::deleteRow),
                refusal("Delete Row of the only row", "[cols=\"2*\"]\n|===\n| a‸\n| b\n|===", ::deleteRow),
                refusal("Delete Column of the only column", "[cols=\"1*\"]\n|===\n| a‸\n\n| b\n|===", ::deleteColumn),
                refusal("Format Table of a table with a span", "|===\n2+| a‸\n\n| b\n| c\n|===", ::formatTable),
                refusal("Insert Column of a table with a span", "|===\n2+| a‸\n\n| b\n| c\n|===") { t, c ->
                    insertColumn(t, c, left = true)
                },
                refusal("Enter on the opening fence", "[cols=\"2*\"]\n|=‸==\n| a\n| b\n|===", ::addRowBelow),
                refusal("Enter on the attribute line", "[col‸s=\"2*\"]\n|===\n| a\n| b\n|===", ::addRowBelow),
                refusal("an edit in a nested table", "|===\na|\n!===\n! x‸\n!===\n|===", ::formatTable),
                refusal(
                    "Format Table of a table with a short last row",
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n|===",
                    ::formatTable,
                ),
                refusal("an edit outside a table", "plain‸ text", ::formatTable),
            )
    }
}
