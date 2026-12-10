package dev.sluide.editors.markupediting

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** [readSmallText]: what of another file is read for ids and headings, and what is refused (ADR 0211). */
class SmallTextTest {
    @TempDir
    lateinit var folder: Path

    @Test
    fun `a regular UTF-8 file is read as written`() {
        val file = Files.writeString(folder.resolve("a.txt"), "Grüße\n")

        assertEquals("Grüße\n", readSmallText(file, 100))
    }

    @Test
    fun `a file of exactly the limit is read and one byte more is not`() {
        val exact = Files.write(folder.resolve("exact.txt"), ByteArray(10) { 'a'.code.toByte() })
        val over = Files.write(folder.resolve("over.txt"), ByteArray(11) { 'a'.code.toByte() })

        assertEquals("a".repeat(10), readSmallText(exact, 10))
        assertNull(readSmallText(over, 10))
    }

    @Test
    fun `bytes that are no UTF-8 give nothing`() {
        val file = Files.write(folder.resolve("bad.txt"), byteArrayOf(0xC3.toByte(), 0x28, 0xFF.toByte()))

        assertNull(readSmallText(file, 100))
    }

    @Test
    fun `a missing file and a folder give nothing`() {
        assertNull(readSmallText(folder.resolve("gone.txt"), 100))
        assertNull(readSmallText(folder, 100))
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `a named pipe is never opened, which would block for ever`() {
        val pipe = folder.resolve("pipe.txt")
        // Where mkfifo is missing (Windows) the test cannot run.
        val made = runCatching { ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue(made, "mkfifo is not available")

        assertNull(readSmallText(pipe, 100))
    }
}
