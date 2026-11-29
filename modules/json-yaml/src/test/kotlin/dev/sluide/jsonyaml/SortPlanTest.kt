package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The pieces of a Sort Keys result and the iterative writer. */
class SortPlanTest {
    private fun written(
        text: String,
        root: SortGroup,
    ): String {
        val out = FormatBuilder()
        assertTrue(SortPlan.write(root, text, out) { false })
        return out.toString()
    }

    private fun group(
        start: Int,
        end: Int,
        vararg parts: SortPart,
    ) = SortGroup(start, end, parts.toList())

    @Test
    fun `a region copies the text around its nested groups`() {
        val text = "0123456789"
        val inner = group(3, 5, SortCopy(3, 5))
        val region = SortPlan.region(1, 8, listOf(inner))
        assertEquals(1, region.start)
        assertEquals(8, region.end)
        assertEquals(3, region.parts.size)
        assertTrue(region.parts[1] === inner)
        assertEquals("1234567", written(text, region))
    }

    @Test
    fun `a region has no empty copies at its ends or between touching groups`() {
        val first = group(1, 3, SortCopy(1, 3))
        val second = group(3, 5, SortCopy(3, 5))
        val region = SortPlan.region(1, 5, listOf(first, second))
        assertEquals(listOf<SortPart>(first, second), region.parts)
        assertEquals(emptyList<SortPart>(), SortPlan.region(2, 2, emptyList()).parts)
    }

    @Test
    fun `a region refuses nested groups that overlap or leave it`() {
        assertThrows(IllegalStateException::class.java) {
            SortPlan.region(0, 10, listOf(group(2, 6), group(5, 8)))
        }
        assertThrows(IllegalStateException::class.java) { SortPlan.region(3, 10, listOf(group(2, 6))) }
        assertThrows(IllegalStateException::class.java) { SortPlan.region(0, 5, listOf(group(2, 6))) }
        // touching the ends is fine
        SortPlan.region(2, 6, listOf(group(2, 6)))
    }

    private fun copies(
        from: Int,
        to: Int,
        skip: Int,
    ): List<Pair<Int, Int>> {
        val parts = ArrayList<SortPart>()
        SortPlan.copyWithout(from, to, skip, parts)
        return parts.map { (it as SortCopy).from to it.to }
    }

    @Test
    fun `copyWithout skips the character at the given place when it is inside`() {
        assertEquals(listOf(2 to 5, 6 to 9), copies(2, 9, 5))
        assertEquals(listOf(3 to 9), copies(2, 9, 2))
        assertEquals(listOf(2 to 8), copies(2, 9, 8))
        assertEquals(listOf(2 to 9), copies(2, 9, 9))
        assertEquals(listOf(2 to 9), copies(2, 9, 1))
        assertEquals(listOf(2 to 9), copies(2, 9, -1))
        assertEquals(emptyList<Pair<Int, Int>>(), copies(4, 4, -1))
        assertEquals(emptyList<Pair<Int, Int>>(), copies(4, 5, 4))
    }

    @Test
    fun `the writer writes copies and literals in order and notes where each group began`() {
        val text = "abcdefgh"
        val inner = group(2, 4, SortCopy(2, 4), SortLiteral("!"))
        val root = group(0, 8, SortCopy(4, 6), inner, SortLiteral("-"), SortCopy(0, 2))
        assertEquals("ef" + "cd!" + "-" + "ab", written(text, root))
        assertEquals(0, root.outStart)
        assertEquals(2, inner.outStart)
    }

    @Test
    fun `the writer handles groups nested 100000 deep`() {
        val text = "x"
        var group = SortGroup(0, 1, listOf(SortCopy(0, 1)))
        repeat(100_000) { group = SortGroup(0, 1, listOf(SortLiteral("("), group, SortLiteral(")"))) }
        val out = FormatBuilder()
        assertTrue(SortPlan.write(group, text, out) { false })
        assertEquals(200_001, out.length)
    }

    @Test
    fun `the writer asks for a cancel every 1024 pieces`() {
        val text = "a"
        val root = SortGroup(0, 1, List(3000) { SortCopy(0, 1) })
        var polls = 0
        assertTrue(
            SortPlan.write(root, text, FormatBuilder()) {
                polls++
                false
            },
        )
        assertEquals(2, polls)
        assertFalse(SortPlan.write(root, text, FormatBuilder()) { true })
        var n = 0
        val partial = FormatBuilder()
        assertFalse(SortPlan.write(root, text, partial) { ++n == 2 })
        assertEquals(2047, partial.length)
    }

    @Test
    fun `the writer notes where the input character at the caret was copied to`() {
        val text = "abcdefgh"

        fun written(caret: Int): Int {
            val inner = group(2, 4, SortCopy(2, 4))
            val root = group(0, 8, SortCopy(4, 6), inner, SortCopy(0, 2), SortLiteral("!"))
            val tracker = CaretTracker(caret)
            assertTrue(SortPlan.write(root, text, FormatBuilder(), tracker) { false })
            return tracker.written
        }
        // the result is "ef" + "cd" + "ab" + "!"
        assertEquals(4, written(0))
        assertEquals(5, written(1))
        assertEquals(2, written(2))
        assertEquals(3, written(3))
        assertEquals(0, written(4))
        assertEquals(1, written(5))
        // not copied: after the last copy of the input's range, and outside the pieces
        assertEquals(-1, written(6))
        assertEquals(-1, written(8))
    }
}
