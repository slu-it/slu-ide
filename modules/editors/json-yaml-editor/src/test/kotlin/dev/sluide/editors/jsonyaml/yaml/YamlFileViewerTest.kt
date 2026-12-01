package dev.sluide.editors.jsonyaml.yaml

import dev.sluide.editors.preview.PreviewMode
import dev.sluide.textediting.CommentSyntax
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YamlFileViewerTest {
    @TempDir
    lateinit var dir: Path

    private fun text(name: String) = dir.resolve(name).apply { writeText("<x/>\n") }

    private fun binary(name: String) =
        dir.resolve(name).apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)) }

    @Test
    fun `YAML files open with a foldable preview in Split that copies its text formatted`() {
        val viewer = YamlFileViewer()
        val names = listOf("config.yml", "values.YAML", "notes.txt", "config.yml.bak", "yml")

        assertEquals(listOf("config.yml", "values.YAML"), names.filter { viewer.canOpen(text(it)) })
        assertFalse(viewer.canOpen(binary("broken.yaml")))
        assertEquals(PreviewMode.SPLIT, YamlPreview().defaultMode)
        assertTrue(YamlPreview().let { it.folds && it.copiesFormatted && it.syncsScroll })
        val toggle = YamlPreview().toggles.single()
        assertEquals("Resolved", toggle.label)
        assertEquals("Show aliases and << merges expanded", toggle.tooltip)
        assertFalse(toggle.selected.get())
        assertEquals(CommentSyntax.HASH, viewer.comment)
    }
}
