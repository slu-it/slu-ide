package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.RecordingEditor
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** What Markdown inserts for the size the Insert Table popup gives; the table's layout is `TableInsertTest`'s. */
class MarkdownInsertTableTest {
    @Test
    fun `the size picked is columns by body rows at the caret, applied as one change selecting the first header`() {
        val recording = RecordingEditor()
        recording.text = "a\n\nb"
        // RecordingEditor keeps the interface's caret 0; the second line's caret tells the caret from the start.
        val editor =
            object : ExtensibleCodeEditor by recording {
                override val caretOffset = 4
            }

        insertNewTable(editor, columns = 2, bodyRows = 1)

        val table = "\n\n| Column 1 | Column 2 |\n| -------- | -------- |\n|          |          |"
        assertEquals(listOf(listOf(OffsetEdit(4, 4, table)) to IndexRange(8, 16)), recording.applied)
    }
}
