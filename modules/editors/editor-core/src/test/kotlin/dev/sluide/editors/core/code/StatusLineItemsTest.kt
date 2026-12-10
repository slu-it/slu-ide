package dev.sluide.editors.core.code

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.text.NumberFormat
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** The texts of the status line's core items; how a code view shows and updates them is `StatusLineUiTest`'s. */
class StatusLineItemsTest {
    private val us = NumberFormat.getIntegerInstance(Locale.US)

    @ParameterizedTest
    @CsvSource(
        "1, 1, 'Ln 1, Col 1'",
        "12, 5, 'Ln 12, Col 5'",
        "12345, 300, 'Ln 12345, Col 300'",
    )
    fun `the caret position names line and column as given, without grouping`(
        line: Int,
        column: Int,
        expected: String,
    ) {
        assertEquals(expected, caretLabel(line, column))
    }

    @ParameterizedTest
    @CsvSource(
        "0, 0, '0 chars'",
        "1, 0, '1 char'",
        "2, 0, '2 chars'",
        "8020, 0, '8,020 chars'",
        "8020, 310, '310 of 8,020 chars'",
        "1, 1, '1 of 1 char'",
        "1234567, 1000, '1,000 of 1,234,567 chars'",
    )
    fun `the characters item counts the text, and the selected ones out of it`(
        length: Int,
        selected: Int,
        expected: String,
    ) {
        assertEquals(expected, charactersLabel(length, selected, us))
    }

    @ParameterizedTest
    @CsvSource("1, '1 line'", "2, '2 lines'", "412, '412 lines'", "12345, '12,345 lines'")
    fun `the lines item counts the lines`(
        lines: Int,
        expected: String,
    ) {
        assertEquals(expected, linesLabel(lines, us))
    }

    @Test
    fun `numbers are grouped as the format does`() {
        val german = NumberFormat.getIntegerInstance(Locale.GERMANY)

        assertEquals("1.234 of 8.020 chars", charactersLabel(8020, 1234, german))
        assertEquals("12.345 lines", linesLabel(12345, german))
    }
}
