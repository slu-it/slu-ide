package dev.sluide.codeintelligence.keypath

import dev.sluide.codeintelligence.FakeCodeEditor
import dev.sluide.codeintelligence.KeyPathSource
import dev.sluide.fileviewers.EditorMenuTarget
import javafx.scene.control.MenuItem
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Duration

/** The registry's entries and the preview items that live as long as an entry: one per editor, closed with it. */
class KeyPathEditorsTest {
    /** An editor that counts the preview providers added and not yet removed. */
    private class PreviewEditor : FakeCodeEditor(Path.of("/p/a.json"), "{}") {
        var providers = 0

        override fun addPreviewMenuItems(items: (EditorMenuTarget) -> List<MenuItem>): AutoCloseable {
            providers++
            var open = true
            return AutoCloseable {
                if (open) providers--
                open = false
            }
        }
    }

    private val editor = PreviewEditor()

    private fun keyPaths() =
        KeyPathEditor(
            editor,
            "JSON",
            KeyPathSource { _, _, _ -> null },
            {},
            { it.run() },
            { _: Duration, _: () -> Unit -> AutoCloseable {} },
            { _, _ -> },
        ) {}

    @Test
    fun `an entry gives the editor one preview provider until its handle is closed`() {
        val keyPaths = keyPaths()
        val handle = KeyPathEditors.register(editor, keyPaths) {}

        assertSame(keyPaths, KeyPathEditors.of(editor))
        assertEquals(1, editor.providers)

        handle.close()

        assertNull(KeyPathEditors.of(editor))
        assertEquals(0, editor.providers)
        keyPaths.close()
    }

    @Test
    fun `an entry that took over replaces the preview provider, and the old handle leaves the new entry alone`() {
        val first = keyPaths()
        val second = keyPaths()
        val firstHandle = KeyPathEditors.register(editor, first) {}
        val secondHandle = KeyPathEditors.register(editor, second) {}

        assertEquals(1, editor.providers, "the first entry's provider went when the second took over")

        firstHandle.close()

        assertSame(second, KeyPathEditors.of(editor))
        assertEquals(1, editor.providers)

        secondHandle.close()

        assertNull(KeyPathEditors.of(editor))
        assertEquals(0, editor.providers)
        first.close()
        second.close()
    }
}
