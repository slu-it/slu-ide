package dev.sluide.editors.markupediting

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EditorTargetTest {
    private val recording = RecordingEditor()
    private val tabs = IndentStyle(useTabs = true, size = 2)
    private val editor =
        object : ExtensibleCodeEditor by recording {
            override val indentStyle = tabs
        }

    @Test
    fun `the target reads the editor's text, selection, editability and indentation`() {
        recording.text = "a\nb"
        recording.selection = IndexRange(1, 3)
        val target = EditorTarget(editor)

        assertEquals("a\nb", target.text)
        assertEquals(IndexRange(1, 3), target.selection)
        assertEquals(tabs, target.indentStyle)
        assertTrue(target.editable)
        recording.canApplyEdits = false
        assertFalse(target.editable)
    }

    @Test
    fun `a change is applied as the editor's edits with its selection, and the editor's refusal is told`() {
        val change = TextChange(listOf(OffsetEdit(0, 1, "x")), IndexRange(1, 1))

        assertTrue(EditorTarget(editor).apply(change))
        recording.takesEdits = false
        assertFalse(EditorTarget(editor).apply(change))

        assertEquals(List(2) { change.edits to change.selection }, recording.applied)
    }
}
