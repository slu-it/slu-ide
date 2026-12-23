package dev.sluide.editors.preview

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.awt.Color
import kotlin.test.assertEquals

class FigureRasterizerTest {
    @ParameterizedTest
    @CsvSource("false, ffffff", "true, 2b2b2b")
    fun `the background is the preview page's colour`(
        dark: Boolean,
        expected: String,
    ) {
        assertEquals(Color(expected.toInt(16)), figureBackground(dark))
    }
}
