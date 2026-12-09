package dev.sluide.editors.markupediting.tables

import javafx.geometry.BoundingBox
import javafx.geometry.Point2D
import javafx.geometry.Rectangle2D
import javafx.scene.input.KeyCode
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Insert Table popup's size model ([TableSize]) and its placement ([insertTablePopupPosition]). */
class TableSizeTest {
    @Test
    fun `it starts at 3 columns and 2 rows, labelled columns by rows`() {
        assertEquals(TableSize(3, 2), TableSize.START)
        assertEquals("3 × 2", TableSize.START.label)
    }

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource(
        "3x2, RIGHT, 4x2",
        "3x2, LEFT, 2x2",
        "3x2, DOWN, 3x3",
        "3x2, UP, 3x1",
        "10x2, RIGHT, 10x2",
        "1x2, LEFT, 1x2",
        "3x10, DOWN, 3x10",
        "3x1, UP, 3x1",
        "3x2, TAB, 3x2",
        "3x2, ENTER, 3x2",
    )
    fun `the arrow keys change the size within 1 to 10, other keys do not`(
        from: String,
        key: KeyCode,
        to: String,
    ) {
        assertEquals(size(to), size(from).after(key))
    }

    @Test
    fun `the square under the pointer is the size's last one, and the size covers the squares up to it`() {
        assertEquals(TableSize(5, 4), TableSize.upTo(column = 4, row = 3))
        assertEquals(TableSize(1, 1), TableSize.upTo(column = 0, row = 0))
        val size = TableSize(3, 2)
        assertTrue(size.covers(0, 0) && size.covers(2, 1))
        assertFalse(size.covers(3, 1), "a column too far")
        assertFalse(size.covers(2, 2), "a row too far")
    }

    @Test
    fun `the popup goes below its anchor, above it without room below, and stays on the screen`() {
        val screen = Rectangle2D(0.0, 0.0, 1000.0, 800.0)
        val anchor = BoundingBox(100.0, 300.0, 40.0, 20.0)
        assertEquals(Point2D(100.0, 320.0), insertTablePopupPosition(anchor, 200.0, 150.0, screen))

        val low = BoundingBox(100.0, 700.0, 40.0, 20.0)
        assertEquals(Point2D(100.0, 550.0), insertTablePopupPosition(low, 200.0, 150.0, screen))

        // Fits on neither side: the side with more room.
        val middle = BoundingBox(100.0, 500.0, 40.0, 20.0)
        assertEquals(Point2D(100.0, -100.0), insertTablePopupPosition(middle, 200.0, 600.0, screen))
        val upper = BoundingBox(100.0, 200.0, 40.0, 20.0)
        assertEquals(Point2D(100.0, 220.0), insertTablePopupPosition(upper, 200.0, 600.0, screen))

        val right = BoundingBox(900.0, 300.0, 40.0, 20.0)
        assertEquals(Point2D(800.0, 320.0), insertTablePopupPosition(right, 200.0, 150.0, screen))
        val wide = BoundingBox(900.0, 300.0, 40.0, 20.0)
        assertEquals(Point2D(0.0, 320.0), insertTablePopupPosition(wide, 1200.0, 150.0, screen))
    }

    @Test
    fun `the popup uses the room up to the screen's edges exactly, on a screen away from the origin`() {
        // A screen right of and below another: x 1000 to 2000, y 200 to 1000.
        val screen = Rectangle2D(1000.0, 200.0, 1000.0, 800.0)
        val anchor = BoundingBox(1100.0, 600.0, 40.0, 20.0)
        // 380 below the anchor, 400 above it.
        assertEquals(
            Point2D(1100.0, 620.0),
            insertTablePopupPosition(anchor, 100.0, 380.0, screen),
            "fits below exactly",
        )
        assertEquals(
            Point2D(1100.0, 200.0),
            insertTablePopupPosition(anchor, 100.0, 400.0, screen),
            "fits above exactly",
        )
        val even = BoundingBox(1100.0, 590.0, 40.0, 20.0)
        // 390 below and above: on neither side, so below, as the room is the same.
        assertEquals(Point2D(1100.0, 610.0), insertTablePopupPosition(even, 100.0, 500.0, screen), "a tie goes below")
        val left = BoundingBox(1000.0, 600.0, 40.0, 20.0)
        assertEquals(
            Point2D(1000.0, 620.0),
            insertTablePopupPosition(left, 1500.0, 100.0, screen),
            "never past the left edge",
        )
    }

    @Test
    fun `the popup takes the visual bounds of the screen its anchor is on, else the primary screen's`() {
        val left = Rectangle2D(0.0, 0.0, 1000.0, 800.0) to Rectangle2D(0.0, 30.0, 1000.0, 770.0)
        val right = Rectangle2D(1000.0, 0.0, 1000.0, 800.0) to Rectangle2D(1000.0, 0.0, 1000.0, 760.0)
        val primary = Rectangle2D(5.0, 5.0, 10.0, 10.0)

        assertEquals(right.second, visualBoundsAt(BoundingBox(1500.0, 300.0, 40.0, 20.0), listOf(left, right), primary))
        assertEquals(left.second, visualBoundsAt(BoundingBox(100.0, 300.0, 40.0, 20.0), listOf(left, right), primary))
        assertEquals(primary, visualBoundsAt(BoundingBox(3000.0, 300.0, 40.0, 20.0), listOf(left, right), primary))

        val top = Rectangle2D(0.0, 0.0, 1000.0, 800.0) to Rectangle2D(0.0, 30.0, 1000.0, 770.0)
        val bottom = Rectangle2D(0.0, 800.0, 1000.0, 800.0) to Rectangle2D(0.0, 800.0, 1000.0, 760.0)
        assertEquals(
            bottom.second,
            visualBoundsAt(BoundingBox(100.0, 1000.0, 40.0, 20.0), listOf(top, bottom), primary),
            "the lower of stacked screens",
        )
        // Across the edge between two screens: the first listed that it reaches into.
        assertEquals(
            right.second,
            visualBoundsAt(BoundingBox(990.0, 300.0, 40.0, 20.0), listOf(right, left), primary),
            "reaching into the right screen",
        )
        assertEquals(
            bottom.second,
            visualBoundsAt(BoundingBox(100.0, 790.0, 40.0, 20.0), listOf(bottom, top), primary),
            "reaching into the lower screen",
        )
    }

    private fun size(written: String): TableSize {
        val (columns, rows) = written.split('x').map(String::toInt)
        return TableSize(columns, rows)
    }
}
