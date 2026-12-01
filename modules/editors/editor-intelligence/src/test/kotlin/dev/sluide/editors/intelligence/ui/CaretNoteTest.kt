package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.intelligence.FakeCodeEditor
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals

/** What a note does without a scene: it is one of the editor's caret overlays while it exists. */
class CaretNoteTest {
    @Test
    fun `a note is registered as a caret overlay of its editor until it closes`() {
        val before = CaretOverlays.editorCount
        val note = CaretNote(FakeCodeEditor(Path.of("a.json"), "x"))
        assertEquals(before + 1, CaretOverlays.editorCount)

        note.close()

        assertEquals(before, CaretOverlays.editorCount)
    }
}
