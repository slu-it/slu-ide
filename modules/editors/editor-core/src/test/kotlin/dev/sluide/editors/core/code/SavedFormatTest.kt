package dev.sluide.editors.core.code

import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.TextEncoding
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
}
