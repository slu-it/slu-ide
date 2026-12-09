package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.KeyPathSource
import javafx.scene.control.MenuItem
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.time.Duration

/** The preview items an attached key path source gives its editor live exactly as long as the attachment. */
class KeyPathFeaturePreviewTest {
    /** An editor that counts the preview providers added and not yet removed. */
    private class PreviewEditor : FakeCodeEditor(Path.of("/p/a.json"), "{}") {
        var providers = 0

        override fun addPreviewMenuItems(items: (Int, Boolean) -> List<MenuItem>): AutoCloseable {
            providers++
            var open = true
            return AutoCloseable {
                if (open) providers--
                open = false
            }
        }
    }

    private object NoStatus : KeyPathStatus {
        override fun show(shown: KeyPathShown) {}

        override fun close() {}
    }

    private val editor = PreviewEditor()

    private val feature =
        KeyPathFeature(
            executor = { it.run() },
            dispatch = { it.run() },
            schedule = { _: Duration, _: () -> Unit -> AutoCloseable {} },
            status = { _, _, _ -> NoStatus },
        )

    @Test
    fun `an attached source gives the editor one preview provider until the handle is closed`() {
        val attached = feature.attach(editor, "JSON", KeyPathSource { _, _, _ -> null }) { _, _ -> }

        assertEquals(1, editor.providers)

        attached.close()

        assertEquals(0, editor.providers)
    }
}
