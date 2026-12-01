package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.intelligence.FakeCodeEditor
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The registry of each editor's diagnostics owner and hover: set until its handle closes, and a handle closed late
 * (after another owner took over) does not remove the newer one. Who registers is the features' tests'.
 */
class EditorDiagnosticsTest {
    private val editor = FakeCodeEditor(Path.of("a.json"), "x")
    private val other = FakeCodeEditor(Path.of("b.json"), "y")

    private val first = DiagnosticsOwner { emptyList() }
    private val second = DiagnosticsOwner { emptyList() }

    @Test
    fun `an owner is the editor's until its handle closes, and a late close leaves the newer owner`() {
        assertNull(EditorDiagnostics.ownerOf(editor))

        val firstHandle = EditorDiagnostics.own(editor, first)
        assertSame(first, EditorDiagnostics.ownerOf(editor))
        assertNull(EditorDiagnostics.ownerOf(other), "only that editor's")

        val secondHandle = EditorDiagnostics.own(editor, second)
        firstHandle.close()
        assertSame(second, EditorDiagnostics.ownerOf(editor))

        secondHandle.close()
        assertNull(EditorDiagnostics.ownerOf(editor))
    }

    @Test
    fun `the hover opens at the offset asked while registered, a late close leaves the newer one`() {
        val asked = mutableListOf<String>()
        assertFalse(EditorDiagnostics.showHoverAt(editor, 3), "no hover")

        val firstHandle =
            EditorDiagnostics.hover(editor) {
                asked += "first $it"
                true
            }
        assertTrue(EditorDiagnostics.showHoverAt(editor, 3))
        assertFalse(EditorDiagnostics.showHoverAt(other, 3), "only that editor's")
        val secondHandle =
            EditorDiagnostics.hover(editor) {
                asked += "second $it"
                false
            }
        firstHandle.close()
        assertFalse(EditorDiagnostics.showHoverAt(editor, 4), "the hover's own answer")

        secondHandle.close()
        assertFalse(EditorDiagnostics.showHoverAt(editor, 5))
        assertEquals(listOf("first 3", "second 4"), asked)
    }
}
