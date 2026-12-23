package dev.sluide.editors.preview

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class FigureCopyTest {
    @ParameterizedTest
    @CsvSource(
        "BITMAP, 100, 50, 1.0",
        "BITMAP, 8192, 4096, 1.0",
        "SVG_IMAGE, 100, 50, 2.0",
        "DRAWING, 123.4, 56.7, 2.0",
        "SVG_IMAGE, 4096, 100, 2.0",
    )
    fun `a bitmap is copied as it is and anything else at 200 percent`(
        kind: FigureKind,
        width: Double,
        height: Double,
        expected: Double,
    ) {
        assertEquals(expected, copyScale(width, height, kind))
    }

    @ParameterizedTest
    @CsvSource("9000, 100", "100, 8193", "6000, 6000")
    fun `a bitmap over the limits is not copied`(
        width: Double,
        height: Double,
    ) {
        assertNull(copyScale(width, height, FigureKind.BITMAP))
    }

    @ParameterizedTest
    @CsvSource(
        // Limited by the width, by the height, by the number of pixels, below 100%.
        "5000, 100, 1.6384",
        "100, 5000, 1.6384",
        "5000, 3000, 1.4956477303607736",
        "20000, 100, 0.4096",
        // The rounding of the pixels at the exact scale would go over the pixel limit.
        "6000, 6000, 0.9653399149341749",
    )
    fun `a drawing over the limits at 200 percent is drawn at the largest scale that fits`(
        width: Double,
        height: Double,
        expected: Double,
    ) {
        val scale = checkNotNull(copyScale(width, height, FigureKind.DRAWING))
        // Exact: a wrong first scale would be shrunk to about the same.
        assertEquals(expected, scale, 1e-9)
        val (pixelWidth, pixelHeight) = pixelSize(width, height, scale)
        assertFalse(exceedsLimits(pixelWidth, pixelHeight), "$pixelWidth × $pixelHeight")
        assertTrue(exceedsLimits(pixelWidth + 2, pixelHeight + 2), "$pixelWidth × $pixelHeight is not the largest")
    }

    @Test
    fun `the pixels are the size times the scale, rounded, and at least one`() {
        assertEquals(247L to 113L, pixelSize(123.4, 56.7, 2.0))
        assertEquals(8192L to 1L, pixelSize(100000.0, 1.0, 0.08192))
    }
}
