package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.plantuml.TestHighlighters
import dev.sluide.editors.preview.PreviewMode
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Which files the PlantUML viewer accepts. */
class PlantUmlFileViewerTest {
    @TempDir
    lateinit var dir: Path

    private fun text(name: String) = dir.resolve(name).apply { writeText("<x/>\n") }

    private fun binary(name: String) =
        dir.resolve(name).apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)) }

    @Test
    fun `PlantUML files open in Split with a zooming preview of their own per view`() {
        val viewer = PlantUmlFileViewer(TestHighlighters.registry)
        val names = listOf("seq.puml", "Class.PLANTUML", "a.pu", "lib.iuml", "seq.puml.txt", "a.md", "puml")

        assertEquals(names.take(4), names.filter { viewer.canOpen(text(it)) })
        assertFalse(viewer.canOpen(binary("broken.puml")))
        assertSame(TestHighlighters.registry.forLanguage("plantuml"), viewer.sourceHighlighter)
        val preview = viewer.newPreview()
        assertNotSame(preview, viewer.newPreview(), "a preview per view")
        assertEquals(PreviewMode.SPLIT, preview.defaultMode)
        assertTrue(preview.zooms)
    }
}
