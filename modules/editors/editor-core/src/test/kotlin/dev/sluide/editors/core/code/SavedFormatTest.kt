package dev.sluide.editors.core.code

import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.TextEncoding
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SavedFormatTest {
    @Test
    fun `writes the ending and the encoding the file was read with`() {
        val format = SavedFormat()
        format.read("a\r\nä\r\n", TextEncoding.WINDOWS_1252)

        assertEquals(LineEnding.CRLF, format.lineEnding)
        assertEquals(TextEncoding.WINDOWS_1252, format.textEncoding)
        assertContentEquals(byteArrayOf(0x78, 0x0D, 0x0A, 0xE4.toByte()), format.encode("x\nä"))
    }

    @Test
    fun `a file without line breaks keeps the ending it had`() {
        val format = SavedFormat()
        format.read("a\r\nb\r\n", TextEncoding.UTF_8)
        format.read("one line", TextEncoding.UTF_8)

        assertEquals(LineEnding.CRLF, format.lineEnding)
    }

    @Test
    fun `a file with mixed endings is written with its most frequent one`() {
        val format = SavedFormat()
        format.read("a\r\nb\r\nc\nd", TextEncoding.UTF_8)

        assertContentEquals("a\r\nb\r\n".toByteArray(), format.encode("a\nb\n"))
    }

    @Test
    fun `an unchanged file's ending is adopted, its encoding only when it follows`() {
        val format = SavedFormat()
        format.read("a\n", TextEncoding.WINDOWS_1252)

        format.unchanged("a\r\n", TextEncoding.UTF_8, encodingFollows = false)
        assertEquals(LineEnding.CRLF, format.lineEnding)
        assertEquals(TextEncoding.WINDOWS_1252, format.textEncoding)

        format.unchanged("a\n", TextEncoding.UTF_8, encodingFollows = true)
        assertEquals(LineEnding.LF, format.lineEnding)
        assertEquals(TextEncoding.UTF_8, format.textEncoding)
    }

    @Test
    fun `converting the encoding is pending until saved or read again`() {
        val format = SavedFormat()
        format.read("ä", TextEncoding.WINDOWS_1252)
        assertTrue(format.encodingConvertible)
        assertFalse(format.converting.get())

        format.convertEncoding()
        assertTrue(format.converting.get())
        assertFalse(format.encodingConvertible)
        assertEquals(TextEncoding.UTF_8, format.textEncoding)

        format.saved()
        assertFalse(format.converting.get())

        format.read("ä", TextEncoding.WINDOWS_1252)
        format.convertEncoding()
        format.read("ä", TextEncoding.WINDOWS_1252)
        assertFalse(format.converting.get())
        assertEquals(TextEncoding.WINDOWS_1252, format.textEncoding)
    }

    @Test
    fun `converting the line ending of an LF file writes CRLF and is pending`() {
        val format = SavedFormat()
        format.read("a\nb\n", TextEncoding.UTF_8)
        assertEquals(LineEnding.CRLF, format.lineEndingTarget)

        format.convertLineEnding()

        assertTrue(format.converting.get())
        assertEquals(LineEnding.CRLF, format.lineEnding)
        assertEquals(LineEnding.CRLF, format.lineEndingProperty.get())
        assertContentEquals("a\r\nb\r\n".toByteArray(), format.encode("a\nb\n"))
    }

    @Test
    fun `converting the line ending of a CRLF or CR file writes LF`() {
        for (raw in listOf("a\r\nb\r\n", "a\rb\r")) {
            val format = SavedFormat()
            format.read(raw, TextEncoding.UTF_8)
            assertEquals(LineEnding.LF, format.lineEndingTarget)

            format.convertLineEnding()

            assertTrue(format.converting.get())
            assertEquals(LineEnding.LF, format.lineEndingProperty.get())
            assertContentEquals("a\nb\n".toByteArray(), format.encode("a\nb\n"))
        }
    }

    @Test
    fun `a mixed file converted to LF is written with LF only`() {
        val format = SavedFormat()
        format.read("a\r\nb\r\nc\nd", TextEncoding.UTF_8)
        format.convertLineEnding()

        assertContentEquals("a\nb\nc\nd".toByteArray(), format.encode("a\nb\nc\nd"))
    }

    @Test
    fun `converting back to the ending on disk is no change`() {
        val format = SavedFormat()
        format.read("a\nb\n", TextEncoding.UTF_8)
        format.convertLineEnding()
        assertTrue(format.converting.get())
        format.convertLineEnding()

        assertEquals(LineEnding.LF, format.lineEndingProperty.get())
        assertFalse(format.converting.get())
    }

    @Test
    fun `saving makes the converted ending the one of the file`() {
        val format = SavedFormat()
        format.read("a\nb\n", TextEncoding.UTF_8)
        format.convertLineEnding()
        format.saved()

        assertFalse(format.converting.get())
        assertEquals(LineEnding.CRLF, format.lineEndingProperty.get())
        format.unchanged("a\r\nb\r\n", TextEncoding.UTF_8, encodingFollows = true)
        assertEquals(LineEnding.CRLF, format.lineEndingProperty.get())
        assertEquals(LineEnding.LF, format.lineEndingTarget)
    }

    @Test
    fun `reading the file again drops a pending line ending conversion even without line breaks`() {
        val format = SavedFormat()
        format.read("a\nb\n", TextEncoding.UTF_8)
        format.convertLineEnding()
        assertTrue(format.converting.get())

        format.read("one line", TextEncoding.UTF_8)

        assertFalse(format.converting.get())
        assertEquals(LineEnding.LF, format.lineEndingProperty.get())
        assertContentEquals("x\ny".toByteArray(), format.encode("x\ny"))
    }

    @Test
    fun `an unchanged file keeps a pending line ending conversion`() {
        val format = SavedFormat()
        format.read("a\nb\n", TextEncoding.UTF_8)
        format.convertLineEnding()

        format.unchanged("a\nb\n", TextEncoding.UTF_8, encodingFollows = true)

        assertTrue(format.converting.get())
        assertEquals(LineEnding.CRLF, format.lineEndingProperty.get())
    }

    @Test
    fun `the encoding property follows reads and the conversion, and is null for a file that is no encoding`() {
        val format = SavedFormat()
        format.read("a", TextEncoding.WINDOWS_1252)
        assertEquals(TextEncoding.WINDOWS_1252, format.encodingProperty.get())

        format.convertEncoding()
        assertEquals(TextEncoding.UTF_8, format.encodingProperty.get())

        format.read("\uFFFD", null)
        assertNull(format.encodingProperty.get())

        format.read("a", TextEncoding.UTF_8)
        assertEquals(TextEncoding.UTF_8, format.encodingProperty.get())

        format.read("a", TextEncoding.WINDOWS_1252)
        format.unchanged("a", TextEncoding.UTF_8, encodingFollows = true)
        assertEquals(TextEncoding.UTF_8, format.encodingProperty.get())
    }

    @Test
    fun `labels of the status items`() {
        assertEquals("UTF-8", encodingLabel(TextEncoding.UTF_8))
        assertEquals("Windows-1252", encodingLabel(TextEncoding.WINDOWS_1252))
        assertEquals("Invalid UTF-8", encodingLabel(null))
        assertEquals("LF", lineEndingLabel(LineEnding.LF))
        assertEquals("CRLF", lineEndingLabel(LineEnding.CRLF))
        assertEquals("CR", lineEndingLabel(LineEnding.CR))
    }

    @Test
    fun `a conversion the file on disk caught up with is no longer pending`() {
        val format = SavedFormat()
        format.read("a\nb\n", TextEncoding.UTF_8)
        format.convertLineEnding()
        assertTrue(format.converting.get())

        format.unchanged("a\r\nb\r\n", TextEncoding.UTF_8, encodingFollows = true)

        assertFalse(format.converting.get())
        assertEquals(LineEnding.CRLF, format.lineEndingProperty.get())
    }

    @Test
    fun `a file that is no encoding stays so until it is read again`() {
        val format = SavedFormat()
        format.read("a\uFFFD", null)

        format.unchanged("a\uFFFD", null, encodingFollows = true)
        assertNull(format.encodingProperty.get())

        // The view stays read-only for such a file, whatever the file decodes to when it is touched.
        format.unchanged("a\uFFFD", TextEncoding.UTF_8, encodingFollows = true)
        assertNull(format.encodingProperty.get())

        format.read("a", TextEncoding.WINDOWS_1252)
        assertEquals(TextEncoding.WINDOWS_1252, format.encodingProperty.get())
    }
}
