package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.diagnostics.EditorDiagnostics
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

    private val editor = FakeCodeEditor(Path.of("a.json"), "abcdef")

    @Test
    fun `opening the hover by key hides the other overlays of the editor, as long as a provider asks`() {
        var hidden = 0
        val other = CaretOverlays.register(editor) { hidden++ }
        val handle = HoverFeature().attach(editor) { listOf(HoverProvider { _, _ -> AutoCloseable {} }) }

        assertTrue(EditorDiagnostics.showHoverAt(editor, 3))

        assertEquals(1, hidden)
        handle.close()
        other.close()
    }

    @Test
    fun `a hover without providers leaves the other overlays`() {
        var hidden = 0
        val other = CaretOverlays.register(editor) { hidden++ }
        val handle = HoverFeature().attach(editor) { emptyList() }

        assertFalse(EditorDiagnostics.showHoverAt(editor, 3))

        assertEquals(0, hidden)
        handle.close()
        other.close()
    }

    @Test
    fun `another overlay showing closes the hover's question that has no answer yet`() {
        var closed = 0
        val handle =
            HoverFeature().attach(editor) {
                listOf(HoverProvider { _, _ -> AutoCloseable { closed++ } })
            }
        val other = CaretOverlays.register(editor) {}
        EditorDiagnostics.showHoverAt(editor, 3)
        assertEquals(0, closed)

        other.shown()

        assertEquals(1, closed)
        handle.close()
        other.close()
    }
}
