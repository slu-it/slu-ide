package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.markupediting.render
import dev.sluide.editors.markupediting.unmark
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** [AsciidocTableFormatSource]: Reformat File and Reformat Selection over the tables of an AsciiDoc file. */
class AsciidocTableFormatSourceTest {
    private val file = Path.of("/w/guide.adoc")

    /**
     * Reformats [marked] (a caret `‸`, or a selection `⟨` `⟩` whose end is the caret) and gives the text after the
     * change with the caret marked, or the result itself when it is no change.
     */
    private fun reformat(marked: String): Any {
        val (text, selection) = unmark(marked)
        val request = FormatRequest(text, selection.takeIf { it.length > 0 }, selection.end, IndentStyle.DEFAULT)
        val result = AsciidocTableFormatSource.format(file, FormatAction.REFORMAT, request) { false }
        if (result !is FormatResult.Changed) return result ?: "null"
        val after = text.replaceRange(result.start, result.end, result.text)
        return render(after, IndexRange(result.caret, result.caret))
    }

    @Test
    fun `it offers Reformat only`() {
        assertEquals(listOf(FormatAction.REFORMAT), AsciidocTableFormatSource.actions)
    }

    @Test
    fun `Reformat File writes every table in the normalised form, and the caret between them moves with the text`() {
        assertEquals(
            "= Title\n\n$TABLE_1\n\nmid‸dle\n\n$TABLE_2\n",
            reformat("= Title\n\n$ROWS_1\n\nmid‸dle\n\n$ROWS_2\n"),
        )
        assertEquals(
            "= Ti‸tle\n\n$TABLE_1\n\nmiddle\n\n$TABLE_2\n",
            reformat("= Ti‸tle\n\n$ROWS_1\n\nmiddle\n\n$ROWS_2\n"),
            "a caret before the tables stays",
        )
    }

    @Test
    fun `Reformat Selection writes only the tables the selection touches`() {
        assertEquals(
            "= Title\n\n$ROWS_1\n\nmiddle\n\n$TABLE_2\n‸",
            reformat("= Title\n\n$ROWS_1\n\nmid⟨dle\n\n$ROWS_2\n⟩"),
        )
        assertEquals(
            "$TABLE_1\n\nmiddle‸\n\n$ROWS_2",
            reformat("$ROWS_1⟨\n\nmiddle⟩\n\n$ROWS_2"),
            "a selection that starts at a table's end touches it",
        )
    }

    @Test
    fun `a table with spans is left as it is`() {
        val spans = "|===\n2+| a | b\n| c | d\n|==="

        assertEquals(FormatResult.Unchanged, reformat(spans))
        assertEquals("in‸\n\n$TABLE_1\n\n$spans", reformat("in‸\n\n$ROWS_1\n\n$spans"))
    }

    @Test
    fun `a caret in a table keeps its place in its cell's text, after the tables before it moved`() {
        assertEquals(
            "$TABLE_1\n\n[cols=\"1*\"]\n|===\n| lo‸ng\n|===",
            reformat("$ROWS_1\n\n[cols=\"1*\"]\n|===\n|   lo‸ng  \n|==="),
        )
        assertEquals(
            "[%header,cols=\"2*\"]\n|===\n| He‸l\n| b\n\n| 12\n| 2\n|===",
            reformat("|===\n| He‸l | b\n\n| 12 | 2\n|==="),
        )
    }

    @Test
    fun `a caret on a fence or an attribute line stays on its line`() {
        assertEquals(
            "a\n\n[%header,cols=\"2*\"]\n|=‸==\n| a\n| b\n\n| c\n| d\n|===",
            reformat("a\n\n|=‸==\n| a | b\n\n| c | d\n|==="),
        )
        assertEquals(
            "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d\n|=‸==",
            reformat("|===\n| a | b\n\n| c | d\n|=‸=="),
        )
    }

    @Test
    fun `a caret in a later cell of a later row keeps its cell`() {
        assertEquals(
            "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d‸d\n|===",
            reformat("|===\n| a | b\n\n| c | d‸d\n|==="),
        )
        assertEquals(
            "[cols=\"3*\"]\n|===\n| a\n| b\n| c\n\n| d\n| e‸e\n| f\n|===",
            reformat("[cols=\"3*\"]\n|===\n| a | b | c\n| d | e‸e | f\n|==="),
        )
    }

    @Test
    fun `a caret at the start of a table or on its attribute lines or at its end stays in place`() {
        assertEquals(
            "x\n\n‸.Title\n[cols=\"1*\"]\n|===\n| a\n|===",
            reformat("x\n\n‸.Title\n[cols=\"1*\"]\n|===\n|   a\n|==="),
        )
        assertEquals(
            "x\n\n.Ti‸tle\n[cols=\"1*\"]\n|===\n| a\n|===",
            reformat("x\n\n.Ti‸tle\n[cols=\"1*\"]\n|===\n|   a\n|==="),
        )
        assertEquals(
            "x\n\n.Title\n[cols=\"1*\"]\n|===\n| a\n|===‸",
            reformat("x\n\n.Title\n[cols=\"1*\"]\n|===\n|   a\n|===‸"),
        )
        assertEquals(
            "x\n\n.Title\n[cols=\"1*\"]\n|===\n| a\n|===\n\ny‸",
            reformat("x\n\n.Title\n[cols=\"1*\"]\n|===\n|   a\n|===\n\ny‸"),
        )
    }

    @Test
    fun `a selection that ends in one table and starts in another formats both`() {
        assertEquals(
            "$TABLE_1\n\nmiddle\n\n$TABLE_2‸",
            reformat("$ROWS_1⟨\n\nmiddle\n\n$ROWS_2⟩"),
        )
    }

    @Test
    fun `a caret on the opening fence stays on it when the attribute lines above it grow`() {
        assertEquals(
            ".T\n[%header,cols=\"2*\"]\n‸|===\n| a\n| b\n\n| c\n| d\n|===",
            reformat(".T\n‸|===\n| a | b\n\n| c | d\n|==="),
        )
    }

    @Test
    fun `a caret right behind a table that grows stays behind it`() {
        assertEquals("$TABLE_1‸", reformat("$ROWS_1‸"))
        assertEquals("$TABLE_1‸\n\n$TABLE_2", reformat("$ROWS_1‸\n\n$ROWS_2"))
    }

    @Test
    fun `a cols list is kept as it is`() {
        assertEquals(
            "x‸\n\n[cols=\"1,2\"]\n|===\n| a\n| b\n|===",
            reformat("x‸\n\n[cols=\"1,2\"]\n|===\n|  a | b\n|==="),
        )
    }

    @Test
    fun `a caret at the start of a later table or on its fences moves with the tables before it`() {
        assertEquals("$TABLE_1\n\n‸$TABLE_2", reformat("$ROWS_1\n\n‸$ROWS_2"))
        assertEquals(
            "$TABLE_1\n\n[cols=\"1*\"]\n‸|===\n| x\n|===",
            reformat("$ROWS_1\n\n[cols=\"1*\"]\n‸|===\n|   x\n|==="),
        )
        assertEquals(
            "$TABLE_1\n\n[cols=\"1*\"]\n|===\n| x\n‸|===",
            reformat("$ROWS_1\n\n[cols=\"1*\"]\n|===\n|   x\n‸|==="),
        )
    }

    @Test
    fun `normalised tables are already formatted, and a cancelled run answers nothing`() {
        assertEquals(FormatResult.Unchanged, reformat("text‸\n\n$TABLE_1\n"))
        assertEquals(FormatResult.Unchanged, reformat("no table‸"))
        val request = FormatRequest(ROWS_1, null, 0, IndentStyle.DEFAULT)
        assertNull(AsciidocTableFormatSource.format(file, FormatAction.REFORMAT, request) { true })
        assertIs<FormatResult.Changed>(AsciidocTableFormatSource.format(file, FormatAction.REFORMAT, request) { false })
    }

    @Test
    fun `a table of five thousand rows is formatted in linear time`() {
        val rows = (1..5_000).joinToString("\n") { "| row $it | b$it | c$it" }
        val text = "|===\n| h1 | h2 | h3\n\n$rows\n|===\n"
        assertFast("table format", { source ->
            AsciidocTableFormatSource.format(
                file,
                FormatAction.REFORMAT,
                FormatRequest(source, null, 0, IndentStyle.DEFAULT),
            ) { false }
            emptyList()
        }, text)
    }

    @Test
    fun `a caret behind the tables moves by their growth, also when text comes before them`() {
        assertEquals("$TABLE_1\n\n$TABLE_2\n\nen‸d", reformat("$ROWS_1\n\n$ROWS_2\n\nen‸d"))
        assertEquals("x\n\n$TABLE_1\n\n$TABLE_2\n\nen‸d", reformat("x\n\n$ROWS_1\n\n$ROWS_2\n\nen‸d"))
        assertEquals(
            "x\n\n$TABLE_1\n\n[cols=\"1*\"]\n|===\n| x‸\n|===",
            reformat("x\n\n$ROWS_1\n\n[cols=\"1*\"]\n|===\n|   x‸  \n|==="),
        )
    }

    @Test
    fun `a caret before the fence of a table that gains an attribute line stays below that line`() {
        assertEquals(
            "x\n\n[%header,cols=\"2*\"]\n‸|===\n| a\n| b\n\n| c\n| d\n|===",
            reformat("x\n\n‸|===\n| a | b\n\n| c | d\n|==="),
        )
        assertEquals(
            ".Ti‸tle\n[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d\n|===",
            reformat(".Ti‸tle\n|===\n| a | b\n\n| c | d\n|==="),
        )
    }

    @Test
    fun `a selection that ends where a table starts formats that table`() {
        assertEquals(
            "x\n\n[%header,cols=\"2*\"]\n‸|===\n| a\n| b\n\n| 1\n| 2\n|===",
            reformat("x⟨\n\n⟩$ROWS_1"),
        )
    }

    private companion object {
        const val ROWS_1 = "|===\n| a | b\n\n| 1 | 2\n|==="
        const val TABLE_1 = "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| 1\n| 2\n|==="
        const val ROWS_2 = "[cols=\"1*\"]\n|===\n|   x  \n|==="
        const val TABLE_2 = "[cols=\"1*\"]\n|===\n| x\n|==="
    }
}
