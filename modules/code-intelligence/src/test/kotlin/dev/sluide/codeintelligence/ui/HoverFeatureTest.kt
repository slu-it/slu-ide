package dev.sluide.codeintelligence.ui

import dev.sluide.codeintelligence.FakeCodeEditor
import dev.sluide.codeintelligence.diagnostics.EditorDiagnostics
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The hover feature on an editor without a binding: it is the editor's hover for the features that open it at an
 * offset, asking the providers given, until its handle closes. The popup itself is `HoverPopupUiTest`'s.
 */
class HoverFeatureTest {
    @Test
    fun `attached to an editor it opens at the offset asked with the providers given until closed, leaves Escape`() {
        val editor = FakeCodeEditor(Path.of("a.json"), "abcdef")
        val asked = mutableListOf<Int>()
        val provider =
            HoverProvider { offset, done ->
                asked += offset
                done(null)
                AutoCloseable {}
            }

        val handle = HoverFeature().attach(editor) { listOf(provider) }
        assertFalse(editor.keyActions.getValue(KeyCodeCombination(KeyCode.ESCAPE))(), "Escape is left alone")

        assertTrue(EditorDiagnostics.showHoverAt(editor, 3))
        assertEquals(listOf(3), asked)

        handle.close()
        assertFalse(EditorDiagnostics.showHoverAt(editor, 4))
        assertEquals(listOf(3), asked)
    }

    @Test
    fun `without providers the hover does not open`() {
        val editor = FakeCodeEditor(Path.of("a.json"), "abcdef")
        HoverFeature().attach(editor) { emptyList() }

        assertFalse(EditorDiagnostics.showHoverAt(editor, 3))
    }
}
