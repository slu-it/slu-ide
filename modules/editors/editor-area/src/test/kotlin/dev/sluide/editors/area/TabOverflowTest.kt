package dev.sluide.editors.area

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TabOverflowTest {
    private val fiveTabs = TabOverflow(List(5) { 100.0 }, 250.0)

    @Test
    fun `tabs that fit do not overflow and cannot scroll`() {
        val overflow = TabOverflow(listOf(100.0, 150.0), 250.0)

        assertFalse(overflow.overflows)
        assertEquals(0, overflow.maxFirst)
        assertEquals(0..1, overflow.visible(0))
        assertEquals(emptyList(), overflow.hidden(0))
    }

    @Test
    fun `only completely visible tabs count as visible`() {
        assertTrue(fiveTabs.overflows)
        assertEquals(0..1, fiveTabs.visible(0))
        assertEquals(listOf(2, 3, 4), fiveTabs.hidden(0))
        assertEquals(listOf(0, 3, 4), fiveTabs.hidden(1))
    }

    @Test
    fun `scrolling stops once the last tab is visible`() {
        assertEquals(3, fiveTabs.maxFirst)
        assertEquals(3, fiveTabs.clamp(7))
        assertEquals(0, fiveTabs.clamp(-1))
        assertEquals(300.0, fiveTabs.offset(3))
    }

    @Test
    fun `revealing scrolls as little as possible`() {
        assertEquals(0, fiveTabs.reveal(1, 0), "already visible")
        assertEquals(2, fiveTabs.reveal(3, 0), "to the right: tab becomes the rightmost visible one")
        assertEquals(1, fiveTabs.reveal(1, 3), "to the left: tab becomes the leftmost visible one")
    }

    @Test
    fun `revealing a tab that is no tab scrolls to the clamped index`() {
        assertEquals(3, fiveTabs.reveal(5, 0), "one past the last tab")
        assertEquals(3, fiveTabs.reveal(7, 0))
        assertEquals(0, fiveTabs.reveal(-1, -5), "left of the first tab")
        assertEquals(0, fiveTabs.reveal(-1, 2))
    }

    @Test
    fun `a tab that is the leftmost visible one stays where it is`() {
        assertEquals(2, fiveTabs.reveal(2, 2))
        assertEquals(4, fiveTabs.reveal(4, 4), "scrolled beyond the last useful position, the tab is still visible")
    }

    @Test
    fun `the last visible tab is not scrolled to even when smaller tabs before the row would fit`() {
        val overflow = TabOverflow(listOf(40.0, 100.0, 100.0, 100.0), 250.0)

        assertEquals(1, overflow.reveal(2, 1))
        assertEquals(2, overflow.reveal(3, 0), "100 + 100 fits, 100 more not")
    }

    @Test
    fun `revealing measures the tabs to the left of the tab, also when they differ in width and fit exactly`() {
        val uneven = TabOverflow(listOf(100.0, 40.0, 200.0, 100.0, 50.0), 250.0)
        val exact = TabOverflow(List(5) { 100.0 }, 200.0)

        assertEquals(3, uneven.reveal(3, 0), "100 + 200 does not fit")
        assertEquals(1, exact.reveal(2, 0), "two tabs of 100 fill the 200 exactly")
    }

    @Test
    fun `a tab wider than the viewport is scrolled to the left edge`() {
        val overflow = TabOverflow(listOf(100.0, 400.0, 100.0), 250.0)

        assertEquals(1, overflow.reveal(1, 0))
        assertEquals(2, overflow.maxFirst)
    }

    @Test
    fun `a dragged tab passes a neighbour once its edge is beyond the neighbour's centre`() {
        val equal = TabOverflow(List(3) { 100.0 }, 250.0)

        assertEquals(0, equal.dropIndex(0, 49.0))
        assertEquals(1, equal.dropIndex(0, 51.0), "right edge beyond the centre of the tab at 100..200")
        assertEquals(2, equal.dropIndex(0, 151.0))
        assertEquals(2, equal.dropIndex(1, 151.0))
        assertEquals(1, equal.dropIndex(2, 149.0), "left edge before the centre of the tab at 100..200")
        assertEquals(0, equal.dropIndex(2, 49.0))
    }

    @Test
    fun `dropping between tabs of different widths, both directions`() {
        val overflow = TabOverflow(listOf(100.0, 200.0, 50.0), 250.0)

        assertEquals(0, overflow.dropIndex(0, 99.0))
        assertEquals(1, overflow.dropIndex(0, 101.0), "right edge beyond the centre of the 200 wide tab")
        assertEquals(2, overflow.dropIndex(0, 226.0), "right edge beyond the centre of the last tab")
        assertEquals(2, overflow.dropIndex(2, 201.0))
        assertEquals(1, overflow.dropIndex(2, 199.0), "left edge before the centre of the 200 wide tab")
        assertEquals(0, overflow.dropIndex(2, 49.0))
    }

    @Test
    fun `a dragged tab with its edge exactly at a centre has not passed that neighbour`() {
        val equal = TabOverflow(List(3) { 100.0 }, 250.0)

        assertEquals(0, equal.dropIndex(2, 50.0))
        assertEquals(0, equal.dropIndex(0, 50.0))
        assertEquals(1, equal.dropIndex(0, 150.0))
    }

    @Test
    fun `dragging beyond either end keeps the tab at that end`() {
        assertEquals(0, fiveTabs.dropIndex(3, -500.0))
        assertEquals(4, fiveTabs.dropIndex(1, 5000.0))
        assertEquals(0, TabOverflow(listOf(100.0), 250.0).dropIndex(0, 5000.0))
    }

    @ParameterizedTest
    @CsvSource(
        "0,-10,0",
        "0,49,0",
        "0,50,1",
        "0,51,1",
        "0,149,1",
        "0,151,2",
        "0,251,3",
        "0,900,3",
        "1,0,1",
        "1,50,2",
        "1,60,2",
        "2,10,2",
        "2,60,3",
    )
    fun `a tab dropped at x goes before the first header from first on whose centre is right of x`(
        first: Int,
        x: Double,
        expected: Int,
    ) {
        assertEquals(expected, TabOverflow(List(3) { 100.0 }, 150.0).insertIndex(first, x))
    }

    @Test
    fun `no tabs`() {
        val overflow = TabOverflow(emptyList(), 250.0)

        assertFalse(overflow.overflows)
        assertEquals(0, overflow.clamp(3))
        assertEquals(emptyList(), overflow.hidden(0))
    }
}
