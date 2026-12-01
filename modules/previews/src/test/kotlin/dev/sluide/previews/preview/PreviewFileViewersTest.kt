package dev.sluide.previews.preview

import dev.sluide.previews.TestFences
import dev.sluide.previews.TestHighlighters
import dev.sluide.previews.bicep.BicepFileViewer
import dev.sluide.previews.markdown.MarkdownFileViewer
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Which files the preview viewers of this module accept. */
class PreviewFileViewersTest {
    @TempDir
    lateinit var dir: Path

    private fun text(name: String) = dir.resolve(name).apply { writeText("<x/>\n") }

    private fun binary(name: String) =
        dir.resolve(name).apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)) }

    @Test
    fun `Bicep files open with their resource graph, parameter files as code`() {
        val names = listOf("main.bicep", "Infra.BICEP", "main.bicepparam", "main.bicep.json", "bicep")
        assertEquals(
            listOf("main.bicep", "Infra.BICEP"),
            names.filter {
                BicepFileViewer(TestHighlighters.registry).canOpen(text(it))
            },
        )
        assertFalse(BicepFileViewer(TestHighlighters.registry).canOpen(binary("broken.bicep")))
    }

    @Test
    fun `which previews have an export`() {
        assertEquals(
            listOf("HTML"),
            MarkdownFileViewer(TestHighlighters.registry, TestFences.registry).newPreview().exports.map { it.label },
        )
    }
}
