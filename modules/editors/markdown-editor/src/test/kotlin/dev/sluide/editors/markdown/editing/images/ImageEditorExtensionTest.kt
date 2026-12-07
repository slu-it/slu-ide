package dev.sluide.editors.markdown.editing.images

import dev.sluide.editors.markdown.editing.RecordingEditor
import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageEditorExtensionTest {
    @TempDir
    lateinit var dir: Path

    private fun extension() =
        ImageEditorExtension(
            ImageSupport(
                { dir },
                RememberedImageFolder(ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList())),
                FakeDialogs(),
                FakeBackground(),
                FakeClipboard(),
            ),
        )

    @Test
    fun `Markdown editors get the paste and the drop handler, and closing the handle removes them`() {
        listOf("x.md", "X.MARKDOWN", "x.mdx").forEach { name ->
            val editor = RecordingEditor(dir.resolve(name))
            val handle = assertNotNull(extension().extend(editor), name)
            assertEquals(1, editor.pastes.size, name)
            assertEquals(1, editor.drops.size, name)

            handle.close()

            assertTrue(editor.pastes.single().closed, name)
            assertTrue(editor.drops.single().closed, name)
        }
    }

    @Test
    fun `other files get nothing`() {
        listOf("x.txt", "README", "x.md.bak").forEach { name ->
            val editor = RecordingEditor(dir.resolve(name))
            assertNull(extension().extend(editor), name)
            assertTrue(editor.pastes.isEmpty() && editor.drops.isEmpty(), name)
        }
    }

    @Test
    fun `it does not attach to confidential content`() {
        assertFalse(extension().attachesToConfidential)
    }
}
