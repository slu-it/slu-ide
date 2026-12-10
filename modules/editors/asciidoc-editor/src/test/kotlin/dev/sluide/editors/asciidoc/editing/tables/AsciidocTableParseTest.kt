package dev.sluide.editors.asciidoc.editing.tables

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [scanAsciidocTables] and [asciidocTableAt]: what a table is, its cells, columns and header. */
class AsciidocTableParseTest {
    private fun only(text: String): AsciidocTable {
        val tables = scanAsciidocTables(text)
        assertEquals(1, tables.size, "tables in: $text")
        return tables.single()
    }

    private fun AsciidocTable.texts(): List<List<String>> = rows.map { row -> row.map { it.text } }

    @Test
    fun `a cell per line table has the rows the column count makes`() {
        val text = "[cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d\n|===\n"

        val table = only(text)

        assertEquals(listOf(listOf("a", "b"), listOf("c", "d")), table.texts())
        assertEquals(2, table.columns)
        assertEquals(0, table.start)
        assertEquals(text.indexOf("|==="), table.fenceStart)
        assertEquals(text.lastIndexOf("|==="), table.closeStart)
        assertEquals(text.length - 1, table.end)
        table.cells.forEach { assertEquals(it.text, text.substring(it.textStart, it.textEnd)) }
        assertEquals("|", text.substring(table.cells[0].start, table.cells[0].start + 1))
    }

    @Test
    fun `a row per line table takes its column count from the first row`() {
        val table = only("|===\n| a | b | c\n| d | e | f\n|===")

        assertEquals(3, table.columns)
        assertEquals(listOf(listOf("a", "b", "c"), listOf("d", "e", "f")), table.texts())
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
        "'[cols=\"3*\"]',3",
        "'[cols=\"1,2,1\"]',3",
        "'[cols=\"2a,^1,>3\"]',3",
        "'[cols=\"2*,1\"]',3",
        "'[%header,cols=3*]',3",
        "'[cols=''1,1'']',2",
        "'[width=50%, cols=\"1,1\"]',2",
        "'[%header]',1",
        "'',1",
    )
    fun `the columns come from the cols attribute, else from the first row`(
        attributes: String?,
        columns: Int,
    ) {
        val text = (if (attributes.isNullOrEmpty()) "" else "$attributes\n") + "|===\n| a\n| b\n|==="

        assertEquals(columns, only(text).columns)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "[%header]\n|===\n| a\n\n| b\n|===",
            "[options=\"header\"]\n|===\n| a\n\n| b\n|===",
            "[opts=header]\n|===\n| a\n\n| b\n|===",
            "[cols=\"1\",options=\"autowidth,header\"]\n|===\n| a\n\n| b\n|===",
            "|===\n| a\n\n| b\n|===",
        ],
    )
    fun `the header is explicit or the first line followed by a blank line`(text: String) {
        assertTrue(only(text).header, text)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "|===\n| a\n| b\n|===",
            "|===\n\n| a\n\n| b\n|===",
            "[%noheader]\n|===\n| a\n\n| b\n|===",
            "[cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d\n|===",
        ],
    )
    fun `no header without the option or a first line that holds the row followed by a blank line`(text: String) {
        assertFalse(only(text).header, text)
    }

    @Test
    fun `a row of one line followed by a blank line is the implicit header of a row per line table`() {
        val table = only("|===\n| a | b\n\n| c | d\n|===")

        assertTrue(table.header)
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d")), table.texts())
    }

    @Test
    fun `a cell goes on in the following lines until the next separator`() {
        val text = "[cols=\"2*\"]\n|===\n| first\n  second line\nthird\n| next\n|===\n"

        val table = only(text)

        assertEquals(listOf("first\n  second line\nthird", "next"), table.cells.map { it.text })
        table.cells.forEach { assertEquals(it.text, text.substring(it.textStart, it.textEnd)) }
    }

    @Test
    fun `an escaped pipe is cell text`() {
        val table = only("|===\n| a \\| b | c\n|===")

        assertEquals(listOf("a \\| b", "c"), table.cells.map { it.text })
    }

    @Test
    fun `an empty cell has its caret place behind the separator and the space`() {
        val text = "[cols=\"3*\"]\n|===\n|\n| \n|  | x\n|==="

        val table = only(text)

        assertEquals(listOf("", "", "", "x"), table.cells.map { it.text })
        val places = table.cells.map { it.textStart }
        assertEquals(text.indexOf("|\n") + 1, places[0])
        assertEquals(text.indexOf("| \n") + 2, places[1])
        assertEquals(text.indexOf("|  |") + 2, places[2])
        assertEquals(table.cells.take(3).map { it.textStart }, table.cells.take(3).map { it.textEnd })
    }

    @Test
    fun `cell specs are read and keep their cell's text apart`() {
        val table = only("|===\n| a ^.^| b a| c\n  more\n|===")

        assertEquals(listOf("a", "b", "c\n  more"), table.cells.map { it.text })
        assertEquals(listOf("", "^.^", "a"), table.cells.map { it.spec })
        assertFalse(table.readOnly)
    }

    @Test
    fun `a spec at the start of a line belongs to the cell after it`() {
        val text = "|===\n| a\n^.^| b\n|==="

        val table = only(text)

        assertEquals(listOf("a", "b"), table.cells.map { it.text })
        assertEquals("^.^", table.cells[1].spec)
        assertEquals(text.indexOf("^.^"), table.cells[1].start)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["2+| a", ".2+| a", "2.3+| a", "3*| a"])
    fun `a span or a duplication makes the table read-only`(first: String) {
        val table = only("|===\n$first\n| b\n|===")

        assertTrue(table.readOnly, first)
        assertEquals(listOf("a", "b"), table.cells.map { it.text }, "still read in text order")
    }

    @Test
    fun `text before the first separator makes the table read-only and loses nothing`() {
        assertTrue(only("|===\nstray\n| a\n|===").readOnly)
    }

    @Test
    fun `a cols list that is no list of columns makes the table read-only`() {
        assertTrue(only("[cols=\"{widths}\"]\n|===\n| a\n|===").readOnly)
        assertTrue(only("[cols=\"99999999*\"]\n|===\n| a\n|===").readOnly)
    }

    @Test
    fun `a nested table is part of its cell and no place`() {
        val text = "[cols=\"2*\"]\n|===\n| a\na|\n!===\n! x\n! y\n!===\n|===\n"

        val table = only(text)

        assertEquals(listOf("a", "\n!===\n! x\n! y\n!==="), table.cells.map { it.text })
        assertEquals(1, table.nested.size)
        assertNull(asciidocTableAt(text, text.indexOf("! x")))
        assertNull(asciidocTableAt(text, text.indexOf("!===")))
        assertNotNull(asciidocTableAt(text, text.indexOf("| a") + 2))
    }

    @Test
    fun `block attribute lines above the fence belong to the table, a blank line ends them`() {
        val text = "para\n\n.The title\n[cols=\"2*\"]\n|===\n| a\n|===\n\n[cols=\"1\"]\n\n|===\n| b\n|===\n"

        val tables = scanAsciidocTables(text)

        assertEquals(listOf(text.indexOf(".The"), text.lastIndexOf("|===\n| b")), tables.map { it.start })
        assertEquals(listOf(".The title", "[cols=\"2*\"]"), tables[0].attributes)
        assertEquals(emptyList(), tables[1].attributes)
    }

    @Test
    fun `an unclosed table is none, and so is a fence inside a listing block`() {
        assertEquals(emptyList(), scanAsciidocTables("|===\n| a\n| b\n").map { it.start })
        assertEquals(emptyList(), scanAsciidocTables("----\n|===\n| a\n|===\n----\n").map { it.start })
        assertEquals(1, scanAsciidocTables("----\ncode\n----\n|===\n| a\n|===\n").size)
    }

    @Test
    fun `tables are found in order and a table ends at the same fence it began with`() {
        val text = "|===\n| a\n|===\n\ntext\n\n|====\n| b\n|===\n| c\n|====\n"

        val tables = scanAsciidocTables(text)

        assertEquals(2, tables.size)
        assertEquals(listOf(listOf("a")), tables[0].texts())
        assertEquals(listOf("b", "===", "c"), tables[1].cells.map { it.text }, "a shorter fence is cell text")
    }

    @Test
    fun `the cell at the caret is the one whose separator the caret is behind`() {
        val text = "[cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n|===\n"
        val cells = only(text).cells

        fun cellAt(caret: Int) = asciidocTableAt(text, caret)?.cell

        assertEquals(0, cellAt(cells[0].start + 1), "right behind the separator")
        assertEquals(0, cellAt(cells[0].textEnd))
        assertEquals(0, cellAt(cells[1].start), "before a separator: the cell before")
        assertEquals(1, cellAt(cells[1].start + 1))
        assertEquals(1, cellAt(text.indexOf("\n\n| c") + 1), "a blank line goes with the cell before")
        assertEquals(2, cellAt(cells[2].textEnd))
    }

    @Test
    fun `a caret on the attribute lines or a fence is in the table but in no cell`() {
        val text = "[cols=\"2*\"]\n|===\n| a\n|===\ntail"

        assertEquals(-1, asciidocTableAt(text, 3)?.cell, "attribute line")
        assertEquals(-1, asciidocTableAt(text, text.indexOf("|===") + 2)?.cell, "opening fence")
        assertEquals(-1, asciidocTableAt(text, text.lastIndexOf("|===") + 4)?.cell, "closing fence")
        assertNull(asciidocTableAt(text, text.length), "behind the table")
        assertNull(asciidocTableAt("plain text", 3))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = [". item", "..hidden", ".", "[unclosed", ". ", "text"])
    fun `a line above the fence that is no attribute line is no part of the table`(above: String) {
        val text = "$above\n|===\n| a\n|==="

        val table = only(text)

        assertEquals(emptyList(), table.attributes)
        assertEquals(text.indexOf("|==="), table.start)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["[x]", ".T", "[[id]]", "[x]  ", ".Title with words", "[%header]"])
    fun `attribute lines above the fence are the table's, without their trailing spaces`(line: String) {
        val table = only("$line\n|===\n| a\n|===")

        assertEquals(listOf(line.trimEnd()), table.attributes)
        assertEquals(0, table.start)
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
        "'cols=\"1000*\"',false",
        "'cols=\"1001*\"',true",
        "'cols=\"500*,500*\"',false",
        "'cols=\"600*,401*\"',true",
        "'cols=\"1;2\"',false",
        "'cols=\"1 2\"',true",
        "'cols=\"a*\"',true",
        "'cols=\"99999999999*\"',true",
    )
    fun `a cols value of up to a thousand columns is read, else the table is read-only`(
        cols: String,
        readOnly: Boolean,
    ) {
        val table = only("[$cols]\n|===\n|===")

        assertEquals(readOnly, table.readOnly, cols)
    }

    @Test
    fun `cols lists count their entries, with repeats, semicolons and empty entries`() {
        assertEquals(2, only("[cols=\"1;2\"]\n|===\n| a\n|===").columns)
        assertEquals(1000, only("[cols=\"1000*\"]\n|===\n| a\n|===").columns)
        assertEquals(3, only("[cols=\"2a,,3\"]\n|===\n| a\n|===").columns)
        assertEquals(1, only("[cols=\"\"]\n|===\n| a\n|===").columns)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "[options='header']",
            "[options=header]",
            "[%autowidth%header]",
            "[opts=\"autowidth, header\"]",
            "[cols=\"1\",%header]",
        ],
    )
    fun `the header option has its spellings`(attributes: String) {
        assertTrue(only("$attributes\n|===\n| a\n| b\n|===").header, attributes)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["[width=50%]", "[options=\"autowidth\"]", "[%autowidth]", "[cols=\"1\"]", "[title=header]"])
    fun `other attributes are no header`(attributes: String) {
        assertFalse(only("$attributes\n|===\n| a\n| b\n|===").header, attributes)
    }

    @Test
    fun `a header needs its row to hold all the cells and a blank line behind it`() {
        assertTrue(only("[cols=\"3*\"]\n|===\n| a | b\n\n| c | d | e\n|===").header, "the cell count does not matter")
        assertFalse(only("|===\n| a\n\nmore | c\n|===").header, "the next line starts no cell")
        assertTrue(only("|===\n| a\n\n// note\na| c\n|===").header, "a comment line is skipped")
        assertTrue(only("|===\n| a\n\n|===").header, "a header without a body")
        assertFalse(only("|===\n| a\n|===").header, "no blank line")
        assertFalse(only("|===\n| a | b\n| c | d\n\n| e | f\n|===").header, "a second line")
    }

    @Test
    fun `a spec needs white space before it, or the start of its line`() {
        val glued = only("|===\n|2+| a\n|===")
        assertEquals(listOf("2+", "a"), glued.cells.map { it.text })
        assertFalse(glued.readOnly)

        val indented = only("|===\n  a| x\n|===")
        assertEquals(listOf("x"), indented.cells.map { it.text })
        assertEquals("a", indented.cells.single().spec)
        assertEquals("|===\n  a| x\n|===".indexOf("a|"), indented.cells.single().start)
    }

    @Test
    fun `an empty cell's place is behind its separator and one space or tab`() {
        val text = "[cols=\"5*\"]\n|===\n|\t\n||\n|x |\n|==="

        val table = only(text)

        assertEquals(listOf("", "", "", "x", ""), table.cells.map { it.text })
        assertEquals(text.indexOf("|\t") + 2, table.cells[0].textStart, "behind a tab")
        assertEquals(
            text.indexOf("||") + 1,
            table.cells[1].textStart,
            "right behind a separator that a separator follows",
        )
        assertEquals(text.indexOf("||") + 2, table.cells[2].textStart, "at the end of the line")
        assertEquals(text.indexOf("x |") + 3, table.cells[4].textStart)
    }

    @Test
    fun `a nested table that is not closed runs to the end of the cell`() {
        val text = "|===\na|\n!===\n! x\n|===\ntail"

        val table = only(text)

        assertEquals(listOf(text.indexOf("!===")..text.indexOf("! x") + 3), table.nested)
        assertEquals(listOf("\n!===\n! x"), table.cells.map { it.text })
    }

    @Test
    fun `a nested table's offsets are inside it with both ends, the lines around it are not`() {
        val text = "|===\na|\nbefore\n!===\n! x\n!===\nafter\n|==="
        val nested = only(text).nested.single()

        assertEquals(text.indexOf("!==="), nested.first)
        assertEquals(text.lastIndexOf("!===") + 4, nested.last)
        assertNull(asciidocTableAt(text, nested.first))
        assertNull(asciidocTableAt(text, nested.last))
        assertNotNull(asciidocTableAt(text, nested.first - 1))
        assertNotNull(asciidocTableAt(text, nested.last + 1))
    }

    @Test
    fun `a table starts and ends where its caret places begin and end`() {
        val text = "x\n[cols=\"2*\"]\n|===\n| a\n| b\n|===\ny"
        val table = only(text)

        assertNull(asciidocTableAt(text, table.start - 1))
        assertEquals(-1, asciidocTableAt(text, table.start)?.cell)
        assertEquals(-1, asciidocTableAt(text, table.end)?.cell)
        assertNull(asciidocTableAt(text, table.end + 1))
        assertEquals(-1, asciidocTableAt(text, table.cells.first().start - 1)?.cell, "before the first separator")
        assertEquals(0, asciidocTableAt(text, table.cells.first().start)?.cell)
        assertEquals(1, asciidocTableAt(text, table.closeStart - 1)?.cell)
        assertEquals(-1, asciidocTableAt(text, table.closeStart)?.cell)
    }

    @Test
    fun `two tables that follow each other are found as they are`() {
        val tables = scanAsciidocTables("|===\n| a\n|===\n\n|===\n| b\n|===\n|===\n| c\n|===")

        assertEquals(listOf(listOf("a"), listOf("b"), listOf("c")), tables.map { t -> t.cells.map { it.text } })
    }

    @Test
    fun `a table without cells has no cell places`() {
        val text = "|===\n|==="

        assertEquals(emptyList(), only(text).cells)
        assertEquals(-1, asciidocTableAt(text, 5)?.cell)
        assertEquals(1, only(text).columns)
    }

    @Test
    fun `a plain number in cols is that many columns and a tilde is a column spec`() {
        assertEquals(3, only("[cols=\"3\"]\n|===\n| a\n| b\n| c\n|===").columns)
        assertEquals(2, only("[cols=\"~,~\"]\n|===\n| a\n| b\n|===").columns)
    }

    @Test
    fun `a spec after text is read as one, as Asciidoctor reads it`() {
        assertEquals(listOf("a", "b"), only("|===\n| a ^.| b\n|===").cells.map { it.text })
        assertEquals("^.", only("|===\n| a ^.| b\n|===").cells[1].spec)
    }

    @Test
    fun `a comment line between the attribute lines and the fence belongs to them`() {
        val table = only("[%header]\n// note\n|===\n| a\n|===")

        assertEquals(listOf("[%header]", "// note"), table.attributes)
        assertTrue(table.header)
    }

    @Test
    fun `a table inside a Markdown style code fence is none`() {
        assertEquals(0, scanAsciidocTables("```text\n|===\n| a\n|===\n```").size)
        assertEquals(1, scanAsciidocTables("```text\n```\n|===\n| a\n|===").size)
    }

    @Test
    fun `an incomplete last row, a foreign format and spans each make the table read-only with a reason`() {
        assertEquals("irregular cells", only("[cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n|===").readOnlyReason)
        assertEquals("other cell format", only("[format=csv]\n|===\na,b\n|===").readOnlyReason)
        assertEquals("other cell format", only("[separator=\"!\"]\n|===\n! a\n|===").readOnlyReason)
        assertEquals("cell spans", only("|===\n2+| a\n|===").readOnlyReason)
        assertNull(only("|===\n| a\n|===").readOnlyReason)
    }

    @Test
    fun `an a cell whose text starts on the next line keeps its first line with its indentation`() {
        val table = only("|===\na|\n  * item\n  * more\n|===")

        assertEquals("\n  * item\n  * more", table.cells.single().text)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "cols=\"1000\"", "cols=\"1,999*\"", "cols=\"\"", "cols=\"1000*\"", "cols=\"0*\"", "cols=\"0\"",
        ],
    )
    fun `cols that give up to a thousand columns leave the table editable`(cols: String) {
        assertFalse(only("[$cols]\n|===\n|===").readOnly, cols)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["cols=\"1001\"", "cols=\"99999999999\"", "cols=\"1,1000*\""])
    fun `cols that give no or too many columns make the table read-only`(cols: String) {
        assertTrue(only("[$cols]\n|===\n|===").readOnly, cols)
        assertTrue(only("[cols=\"${List(1001) { "1" }.joinToString(",")}\"]\n|===\n|===").readOnly, "1001 entries")
        assertFalse(only("[cols=\"${List(1000) { "1" }.joinToString(",")}\"]\n|===\n|===").readOnly, "1000 entries")
    }

    @Test
    fun `attribute lines are brackets, a title or a comment of two slashes`() {
        assertEquals(listOf("//x"), only("//x\n|===\n| a\n|===").attributes)
        assertEquals(emptyList(), only("///x\n|===\n| a\n|===").attributes)
        assertEquals(emptyList(), only("a]\n|===\n| a\n|===").attributes)
        assertEquals(emptyList(), only("[x] done\n|===\n| a\n|===").attributes)
        assertEquals(1, scanAsciidocTables("````\n|===\n| a\n|===").size, "four backticks open no code block")
    }

    @Test
    fun `an l cell starts on the next line like an a cell and a text on the separator's line stays`() {
        assertEquals("\n  x", only("|===\nl|\n  x\n|===").cells.single().text)
        assertEquals("x", only("|===\na| x\n|===").cells.single().text)
        assertEquals("x", only("|===\nm|\n  x\n|===").cells.single().text)
        assertEquals("x", only("|===\n^|\n  x\n|===").cells.single().text)
        assertEquals("x", only("|===\n|\n  x\n|===").cells.single().text)
    }

    @Test
    fun `an empty cell's caret place is behind its separator and one blank`() {
        val text = "|===\n|\n|\t\n| \n|==="

        assertEquals(
            listOf(
                text.indexOf("|\n") + 1,
                text.indexOf("|\t") + 2,
                text.indexOf("| \n") + 2,
            ),
            only(text).cells.map {
                it.textStart
            },
        )
    }

    @Test
    fun `a word before a pipe is no spec and the first line with cells gives the columns`() {
        assertEquals("x word", only("|===\n| x word| b\n|===").cells.first().text)
        assertEquals(2, only("|===\n\n| a | b\n| c | d\n|===").columns)
        assertEquals(2, only("|===\n| a | b\n| c | d\n|===").columns)
    }

    @Test
    fun `an implicit header needs one non-blank line, a blank one and then a cell`() {
        assertFalse(only("|===\n\n\n| A | B\n| c | d\n|===").header, "a blank line first")
        assertTrue(only("|===\n| a\n\n\n| c\n|===").header, "blank lines are skipped")
        assertFalse(only("|===\n| a\n| b\n\n| c\n|===").header, "no blank line behind the first")
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["cols=\"0*\"", "cols=\"0\"", "cols=\"\"", "cols=\" \""])
    fun `a cols that gives no column counts as no cols, the first line gives the columns`(cols: String) {
        val table = only("[$cols]\n|===\n| a | b\n|===")

        assertFalse(table.readOnly, cols)
        assertEquals(2, table.columns, cols)
        assertEquals(1, table.rows.size, cols)
    }

    @Test
    fun `a cell without a style letter takes the style of its column from cols`() {
        val table = only("[cols=\"1,3a\"]\n|===\n| x |\n  indented literal\n|===")

        assertEquals(listOf("x", "\n  indented literal"), table.cells.map { it.text })
        assertEquals("\n  b", only("[cols=\"2*l\"]\n|===\n| a |\n  b\n|===").cells[1].text)
        assertEquals("b", only("[cols=\"1,3a\"]\n|===\n| x m|\n  b\n|===").cells[1].text)
        assertEquals("\n  b", only("[cols=\"1,3a\"]\n|===\n| x ^|\n  b\n|===").cells[1].text)
        assertEquals("b", only("[cols=\"1,3\"]\n|===\n| x |\n  b\n|===").cells[1].text)
    }
}
