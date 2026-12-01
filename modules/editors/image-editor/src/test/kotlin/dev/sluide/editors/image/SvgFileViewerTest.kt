package dev.sluide.editors.image

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SvgFileViewerTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `SVG previews open their text files`() {
        val names = listOf("index.html", "old.HTM", "page.xhtml", "icon.svg", "notes.txt", "pom.xml")
        val opened = names.filter { SvgFileViewer().canOpen(dir.resolve(it).apply { writeText("<x/>\n") }) }
        assertEquals(listOf("icon.svg"), opened)
        val binary = dir.resolve("broken.svg").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)) }
        assertFalse(SvgFileViewer().canOpen(binary))
    }

    @Test
    fun `the SVG preview exports PNGs at three scales and a custom size`() {
        assertEquals(
            listOf("PNG 100%", "PNG 200%", "PNG 300%", "PNG Custom…"),
            SvgFileViewer().newPreview().exports.map { it.label },
        )
    }
}
