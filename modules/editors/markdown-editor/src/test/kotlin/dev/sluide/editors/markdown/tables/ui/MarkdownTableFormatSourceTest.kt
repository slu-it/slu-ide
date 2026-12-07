package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.markdown.tables.mark
import dev.sluide.editors.markdown.tables.unmark
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** [MarkdownTableFormatSource]: Reformat File and Reformat Selection over the tables of a Markdown file. */
class MarkdownTableFormatSourceTest {
    private val file = Path.of("/w/README.md")

    /**
     * Reformats [marked] (a caret `‸`, or a selection `«` `»` whose end is the caret) and gives the text after the
     * change with the caret marked, or the result itself when it is no change.
     */
    private fun reformat(marked: String): Any {
        val (text, selection) = unmark(marked)
        val request =
            FormatRequest(text, selection.takeIf { it.length > 0 }, selection.end, IndentStyle.DEFAULT)
        val result = MarkdownTableFormatSource.format(file, FormatAction.REFORMAT, request) { false }
        if (result !is FormatResult.Changed) return result ?: "null"
        val after = text.replaceRange(result.start, result.end, result.text)
        return mark(after, IndexRange(result.caret, result.caret))
    }

    @Test
    fun `it offers Reformat only`() {
        assertEquals(listOf(FormatAction.REFORMAT), MarkdownTableFormatSource.actions)
    }

    @Test
    fun `Reformat File aligns every table, and the caret between them moves with the text`() {
        assertEquals(
            "# Title\n\n$TABLE_1\n\nmid‸dle\n\n$TABLE_2\n",
            reformat("# Title\n\n$RAGGED_1\n\nmid‸dle\n\n$RAGGED_2\n"),
        )
        assertEquals(
            "# Ti‸tle\n\n$TABLE_1\n\nmiddle\n\n$TABLE_2\n",
            reformat("# Ti‸tle\n\n$RAGGED_1\n\nmiddle\n\n$RAGGED_2\n"),
            "a caret before the tables stays",
        )
    }

    @Test
    fun `Reformat Selection aligns only the tables the selection touches`() {
        assertEquals(
            "# Title\n\n$RAGGED_1\n\nmiddle\n\n$TABLE_2\n‸",
            reformat("# Title\n\n$RAGGED_1\n\nmid«dle\n\n$RAGGED_2\n»"),
        )
    }

    @Test
    fun `a caret in a table keeps its place in its cell's text, after the tables before it moved`() {
        assertEquals(
            "$TABLE_1\n\n| x         |\n| --------- |\n| long ce‸ll |",
            reformat("$RAGGED_1\n\n| x |\n|-|\n| long ce‸ll |"),
        )
        assertEquals(
            "| Hel‸  | b   |\n| ---- | --- |\n| 1234 | 2   |",
            reformat("| Hel‸ | b |\n|-|-|\n| 1234 | 2 |"),
        )
    }

    @Test
    fun `a caret in a cell's padding goes to the nearest end of its text, one in the delimiter row to the header's`() {
        assertEquals("| a   | b‸   |\n| --- | --- |\n| 1   | 2   |", reformat("| a | b  ‸ |\n|-|-|\n| 1 | 2 |"))
        assertEquals("| a   | ‸b   |\n| --- | --- |\n| 1   | 2   |", reformat("| a | ‸  b |\n|-|-|\n| 1 | 2 |"))
        assertEquals("| a   | ‸b   |\n| --- | --- |\n| 1   | 2   |", reformat("| a | b |\n|-|-‸|\n| 1 | 2 |"))
        // Rows without their outer pipes.
        assertEquals("| a    | b   |\n| ---- | --- |\n| lon‸g | 2   |", reformat("a | b\n-|-\nlon‸g | 2"))
    }

    @Test
    fun `a caret at a table's very start or end is in it`() {
        assertEquals("text\n\n| ‸a   | b   |\n| --- | --- |\n| 1   | 2   |", reformat("text\n\n‸$RAGGED_1"))
        assertEquals("text\n\n| a   | b   |\n| --- | --- |\n| 1   | 2‸   |", reformat("text\n\n$RAGGED_1‸"))
    }

    @Test
    fun `a selection that ends at a table's start or starts at its end touches it`() {
        assertEquals(
            "$RAGGED_1\n\nmiddle\n\n| ‸x         |\n| --------- |\n| long cell |",
            reformat("$RAGGED_1\n\nmid«dle\n\n»$RAGGED_2"),
        )
        assertEquals(
            "$TABLE_1\n\nmiddle‸\n\n$RAGGED_2",
            reformat("$RAGGED_1«\n\nmiddle»\n\n$RAGGED_2"),
        )
    }

    @Test
    fun `a caret in a table the selection does not touch moves only with the text`() {
        // A request's caret need not be an end of its selection.
        val text = "$RAGGED_1\n\nmiddle\n\n$RAGGED_2"

        fun result(
            selection: IndexRange,
            caret: Int,
        ) = assertIs<FormatResult.Changed>(
            MarkdownTableFormatSource.format(
                file,
                FormatAction.REFORMAT,
                FormatRequest(text, selection, caret, IndentStyle.DEFAULT),
            ) {
                false
            },
        )

        val second = result(IndexRange(text.indexOf("long"), text.length), text.indexOf("1 |"))
        assertEquals("$RAGGED_1\n\nmiddle\n\n$TABLE_2", second.text)
        assertEquals(text.indexOf("1 |"), second.caret, "in the first table, before the one aligned")

        val first = result(IndexRange(0, 3), text.indexOf("long"))
        assertEquals("$TABLE_1\n\nmiddle\n\n$RAGGED_2", first.text)
        assertEquals(text.indexOf("long") + TABLE_1.length - RAGGED_1.length, first.caret, "in the second, after it")
    }

    @Test
    fun `aligned tables are already formatted, and a cancelled run answers nothing`() {
        assertEquals(FormatResult.Unchanged, reformat("text‸\n\n$TABLE_1\n"))
        assertEquals(FormatResult.Unchanged, reformat("no table‸"))
        val request = FormatRequest(RAGGED_1, null, 0, IndentStyle.DEFAULT)
        assertNull(MarkdownTableFormatSource.format(file, FormatAction.REFORMAT, request) { true })
        assertIs<FormatResult.Changed>(MarkdownTableFormatSource.format(file, FormatAction.REFORMAT, request) { false })
    }

    private companion object {
        const val RAGGED_1 = "| a | b |\n|-|-|\n| 1 | 2 |"
        const val TABLE_1 = "| a   | b   |\n| --- | --- |\n| 1   | 2   |"
        const val RAGGED_2 = "| x |\n|-|\n| long cell |"
        const val TABLE_2 = "| x         |\n| --------- |\n| long cell |"
    }
}
