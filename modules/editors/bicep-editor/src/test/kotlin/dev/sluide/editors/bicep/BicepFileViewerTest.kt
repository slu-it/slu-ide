package dev.sluide.editors.bicep

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Which files the Bicep viewer accepts. */
class BicepFileViewerTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `Bicep files open with their resource graph, parameter files as code`() {
        val names = listOf("main.bicep", "Infra.BICEP", "main.bicepparam", "main.bicep.json", "bicep")
        val viewer = BicepFileViewer(TestHighlighters.registry)
        assertEquals(
            listOf("main.bicep", "Infra.BICEP"),
            names.filter { viewer.canOpen(dir.resolve(it).apply { writeText("<x/>\n") }) },
        )
        val binary = dir.resolve("broken.bicep").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)) }
        assertFalse(viewer.canOpen(binary))
    }
}
