package dev.sluide.editors.table

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which files the cookie-jar viewer accepts and what the CSV preview offers. */
class TableFileViewerTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `cookie jars open as tables`() {
        val names = listOf("http-client.cookies", "saved.COOKIES", "cookies", "cookies.txt")
        assertEquals(
            names.take(2),
            names.filter { CookiesFileViewer().canOpen(dir.resolve(it).apply { writeText("<x/>\n") }) },
        )
        val broken = dir.resolve("broken.cookies").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01)) }
        assertFalse(CookiesFileViewer().canOpen(broken))
    }

    @Test
    fun `the CSV preview has no outline and no exports`() {
        assertFalse(CsvFileViewer().newPreview().hasOutline)
        assertTrue(CsvFileViewer().newPreview().exports.isEmpty())
    }
}
