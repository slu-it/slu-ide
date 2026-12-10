package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.RecordingEditor
import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import javafx.scene.control.IndexRange
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** [newTable]: where the table of the Insert Table popup goes and where the caret lands. */
class AsciidocTableInsertTest {
    private fun insert(
        marked: String,
        columns: Int = 2,
        bodyRows: Int = 1,
    ): String {
        val (text, selection) = unmark(marked)
        return newTable(text, selection.end, bodyRows, columns).appliedTo(text)!!
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '#',
        value = [
            "an empty document#‸#$BLOCK_START",
            "a blank line after a paragraph#para\\n\\n‸#para\\n\\n$BLOCK_START",
            "the end of a line goes behind it, after a blank line#para‸ text#para text\\n\\n$BLOCK_START",
            "a line that another follows gets a blank line after the table#para‸ text\\nnext#para text\\n\\n$BLOCK_START\\n\\nnext",
            "a blank line between two lines#a\\n‸\\nb#a\\n\\n$BLOCK_START\\n\\nb",
            "a blank line between blank lines#a\\n\\n‸\\n\\nb#a\\n\\n$BLOCK_START\\n\\nb",
        ],
    )
    fun `the table stands on its own lines with a blank line around it, the caret in its first header cell`(
        name: String,
        marked: String,
        expected: String,
    ) {
        assertEquals(expected.replace("\\n", "\n"), insert(marked.replace("\\n", "\n")))
    }

    @Test
    fun `it has the size the popup gave, a header row of empty cells above the body rows`() {
        val table = scanAsciidocTables(unmark(insert("‸", columns = 3, bodyRows = 2)).first).single()

        assertEquals(3, table.columns)
        assertEquals(3, table.rows.size)
        assertEquals(true, table.header)
        assertEquals(listOf("[%header,cols=\"3*\"]"), table.attributes)
        assertEquals(List(9) { "" }, table.cells.map { it.text })
    }

    @Test
    fun `the size picked is applied at the caret as one change selecting the first header cell`() {
        val recording = RecordingEditor()
        recording.text = "a\n\nb"
        // RecordingEditor keeps the interface's caret 0; the second line's caret tells the caret from the start.
        val editor =
            object : ExtensibleCodeEditor by recording {
                override val caretOffset = 4
            }

        insertNewTable(editor, columns = 2, bodyRows = 1)

        val block = "[%header,cols=\"2*\"]\n|===\n| \n| \n\n| \n| \n|==="
        val first = 4 + 2 + block.indexOf("| \n") + 2
        assertEquals(listOf(listOf(OffsetEdit(4, 4, "\n\n$block")) to IndexRange(first, first)), recording.applied)
    }

    private companion object {
        const val BLOCK_START = "[%header,cols=\"2*\"]\\n|===\\n| ‸\\n| \\n\\n| \\n| \\n|==="
    }
}
