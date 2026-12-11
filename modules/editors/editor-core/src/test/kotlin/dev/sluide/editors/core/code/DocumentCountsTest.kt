package dev.sluide.editors.core.code

import dev.sluide.editors.core.WordCountResult
import dev.sluide.editors.core.WordCounter
import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.TextEncoding
import dev.sluide.textediting.decodeText
import javafx.scene.control.IndexRange
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.text.NumberFormat
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The words and size items' numbers and texts; how a code view shows and recounts them is `DocumentCountsUiTest`'s. */
class DocumentCountsTest {
    private val us = NumberFormat.getIntegerInstance(Locale.US)

    /** Texts as an editor holds them: ASCII, 2-, 3- and 4-byte UTF-8, a BOM, breaks with and without a final one. */
    private val texts =
        listOf(
            "",
            "plain ascii\nwith a final break\n",
            "no final break\nhere",
            "\n\n",
            "é ñ ü ß\n",
            "€ ‰ “quoted” 中文 ✓\n",
            "emoji 😀 and 𝄞\nend",
            "\uFEFFa text that kept its byte order mark\n",
            "a\nä\n€\n😀\n",
            "\u007F\u0080 \u07FF\u0800 \uFFFF\n",
        )

    /** Texts saving refuses in UTF-8: lone surrogates. */
    private val unencodableInUtf8 =
        listOf("a\uD800b\n", "\uDC00", "x\uD83D", "\uDE00\uD83D\n", "a\uDC00", "\uDC00\uDC00")

    /** The format of a file read with [ending] in [encoding]. */
    private fun format(
        encoding: TextEncoding,
        ending: LineEnding,
    ) = SavedFormat().apply { read("a${ending.separator}", encoding) }

    @Test
    fun `the size is what saving writes, in every encoding and line ending`() {
        var compared = 0
        var refused = 0
        for (text in texts + unencodableInUtf8) {
            for (encoding in TextEncoding.entries) {
                for (ending in LineEnding.entries) {
                    val format = format(encoding, ending)
                    val size = encodedSize(text, encoding, ending)
                    val saved =
                        try {
                            format.encode(text)
                        } catch (_: IOException) {
                            null
                        }
                    val case = "${text.map { "%04X".format(it.code) }} in $encoding with $ending"
                    if (saved != null) {
                        assertEquals(saved.size.toLong(), size, case)
                        compared++
                    } else {
                        val replaced = ending.restore(text).toByteArray(encoding.charset)
                        assertEquals(replaced.size.toLong(), size, "$case: as with a ? for each refused character")
                        refused++
                    }
                }
            }
        }
        assertTrue(compared > 30 && refused > 15, "both kinds are compared: $compared saved, $refused refused")
    }

    @Test
    fun `a byte order mark stays in the text and counts its three bytes`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "a\n".toByteArray()
        val decoded = assertNotNull(decodeText(bytes))

        assertEquals("\uFEFFa\n", decoded.text)
        assertContentEquals(bytes, format(TextEncoding.UTF_8, LineEnding.LF).encode(decoded.text))
        assertEquals(5, encodedSize(decoded.text, TextEncoding.UTF_8, LineEnding.LF))
    }

    @Test
    fun `characters count by their bytes in UTF-8 and one each in Windows-1252, breaks by the line ending`() {
        assertEquals(1 + 2 + 3 + 4, encodedSize("aé€😀", TextEncoding.UTF_8, LineEnding.LF))
        assertEquals(3, encodedSize("aé€", TextEncoding.WINDOWS_1252, LineEnding.LF))
        assertEquals(1, encodedSize("😀", TextEncoding.WINDOWS_1252, LineEnding.LF), "one ? for the pair")
        assertEquals(1, encodedSize("\uD800", TextEncoding.UTF_8, LineEnding.LF), "a lone surrogate: one ?")
        assertEquals(1 + 2 + 1, encodedSize("a\nb", TextEncoding.UTF_8, LineEnding.CRLF))
        assertEquals(3, encodedSize("a\nb", TextEncoding.UTF_8, LineEnding.CR))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "0|0 B", "1|1 B", "999|999 B", "1000|1.0 kB", "1049|1.0 kB", "1050|1.1 kB", "4321|4.3 kB",
            "99949|99.9 kB", "99950|100 kB", "100000|100 kB", "999499|999 kB", "999500|1.0 MB", "999950|1.0 MB",
            "1000000|1.0 MB", "1049999|1.0 MB", "99950000|100 MB", "999499999|999 MB", "999500000|1.0 GB",
            "1234000000|1.2 GB", "999499999999|999 GB", "999500000000|1,000 GB", "12345000000000|12,345 GB",
        ],
    )
    fun `the size is shown in decimal units, one decimal below 100, rounded half up into the next unit`(
        bytes: Long,
        expected: String,
    ) {
        assertEquals(expected, sizeLabel(bytes, Locale.US))
    }

    @Test
    fun `the size takes the locale's digits, decimal separator and grouping`() {
        assertEquals("4,3 kB", sizeLabel(4321, Locale.GERMANY))
        assertEquals("1.235 GB", sizeLabel(1_234_500_000_000, Locale.GERMANY))
        assertEquals("812 B", sizeLabel(812, Locale.GERMANY))
        // Arabic-Indic digits, decimal separator U+066B and grouping U+066C, as the JDK's CLDR data has them (jshell).
        val egypt = Locale.forLanguageTag("ar-EG")
        assertEquals("\u0664\u066B\u0663 kB", sizeLabel(4321, egypt))
        assertEquals("\u0661\u0662\u066C\u0663\u0664\u0665 GB", sizeLabel(12_345_000_000_000, egypt))
        assertEquals("\u0668\u0661\u0662 B", sizeLabel(812, egypt))
    }

    @Test
    fun `the size's tooltip has the exact bytes, and says when they are counted as UTF-8`() {
        assertEquals("4,321 bytes", sizeTooltip(4321, true, us))
        assertEquals("1 byte", sizeTooltip(1, true, us))
        assertEquals("0 bytes", sizeTooltip(0, true, us))
        assertEquals("4.321 bytes", sizeTooltip(4321, true, NumberFormat.getIntegerInstance(Locale.GERMANY)))
        assertEquals(
            "1,234 bytes as UTF-8 (the file is neither valid UTF-8 nor Windows-1252)",
            sizeTooltip(1234, false, us),
        )
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "0||0 words", "1||1 word", "2||2 words", "1234||1,234 words", "1234|56|56 of 1,234 words",
            "1234|0|0 of 1,234 words", "1|1|1 of 1 word", "5000|1200|1,200 of 5,000 words",
        ],
    )
    fun `the words name all of them, with a selection how many of all`(
        words: Int,
        selected: Int?,
        expected: String,
    ) {
        assertEquals(expected, wordsLabel(WordCountResult(words, selected), us))
    }

    @Test
    fun `the words are grouped as the format does`() {
        assertEquals(
            "1.234 words",
            wordsLabel(WordCountResult(1234, null), NumberFormat.getIntegerInstance(Locale.GERMANY)),
        )
    }

    @Test
    fun `a count takes the snapshot's counter, selection, encoding and line ending`() {
        val selected = IndexRange(1, 3)
        val counter = WordCounter { text, selection -> WordCountResult(text.length, selection.length) }
        val snapshot = CountSnapshot("aé\nb", selected, TextEncoding.UTF_8, LineEnding.CRLF, false, counter)

        assertEquals(DocumentCounts(WordCountResult(4, 2), 6, false), countDocument(snapshot))
        assertEquals(
            DocumentCounts(null, 4, true),
            countDocument(CountSnapshot("aé\nb", selected, TextEncoding.WINDOWS_1252, LineEnding.LF, true, null)),
            "no counter, no words",
        )
    }
}
