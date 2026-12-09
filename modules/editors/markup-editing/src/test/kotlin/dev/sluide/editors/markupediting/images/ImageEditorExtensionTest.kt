package dev.sluide.editors.markupediting.images

import dev.sluide.editors.markupediting.ImageEditorExtension
import dev.sluide.editors.markupediting.ImageSupport
import dev.sluide.editors.markupediting.RecordingEditor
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

    private val syntax = TestLinkSyntax()

    /** Applies to the files named `.doc`; the predicate gets the editor's file. */
    private fun extension() =
        ImageEditorExtension(
            ImageSupport(
                { dir },
                RememberedImageFolder(ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList())),
                FakeDialogs(),
                FakeBackground(),
                FakeClipboard(),
            ),
            { it.fileName.toString().endsWith(".doc") },
            syntax,
        )

    @Test
    fun `editors of the files it applies to get the paste and the drop handler, and closing the handle removes them`() {
        val editor = RecordingEditor(dir.resolve("x.doc"))
        val handle = assertNotNull(extension().extend(editor))
        assertEquals(1, editor.pastes.size)
        assertEquals(1, editor.drops.size)

        handle.close()

        assertTrue(editor.pastes.single().closed)
        assertTrue(editor.drops.single().closed)
    }

    @Test
    fun `the drop handler writes its links with the syntax given, an image on an empty line as a block`() {
        val editor = RecordingEditor(dir.resolve("x.doc"))
        extension().extend(editor)

        assertTrue(editor.drops.single().item(listOf(dir.resolve("a.png"), dir.resolve("b.pdf")), 0))

        val calls = listOf("image a ${dir.resolve("a.png")} $dir true", "file b.pdf ${dir.resolve("b.pdf")} $dir")
        assertEquals(calls, syntax.calls)
    }

    @Test
    fun `other files get nothing`() {
        listOf("x.txt", "x.doc.bak").forEach { name ->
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
