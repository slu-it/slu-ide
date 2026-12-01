package dev.sluide.editors.mermaid

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Which files the Mermaid viewer accepts. */
class MermaidFileViewerTest {
    @TempDir
    lateinit var dir: Path

    private fun text(name: String) = dir.resolve(name).apply { writeText("<x/>\n") }

    private fun binary(name: String) =
        dir.resolve(name).apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)) }

    @Test
    fun `Mermaid previews open their text files`() {
        val names = listOf("flow.mmd", "Chart.MERMAID", "a.md", "flow.mmd.txt", "mermaid")
        assertEquals(
            listOf("flow.mmd", "Chart.MERMAID"),
            names.filter {
                MermaidFileViewer(TestHighlighters.registry).canOpen(text(it))
            },
        )
        assertFalse(MermaidFileViewer(TestHighlighters.registry).canOpen(binary("broken.mmd")))
    }
}
