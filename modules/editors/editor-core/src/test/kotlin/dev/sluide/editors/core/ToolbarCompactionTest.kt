package dev.sluide.editors.core

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which groups of a [WrappingToolbar] show compact for a width ([toolbarCompaction], ADR 0207); plain numbers. */
class ToolbarCompactionTest {
    private fun group(
        full: Double,
        compact: Double? = null,
        rank: Int = Int.MAX_VALUE,
    ) = ToolbarEntry(ToolbarUnit(full, group = true), compact?.let { ToolbarUnit(it, group = true) }, rank)

    private val plain = ToolbarEntry(ToolbarUnit(20.0))
    private val a = group(100.0, 30.0, rank = 10)
    private val b = group(100.0, 30.0, rank = 20)
    private val c = group(80.0, 30.0, rank = 20)
    private val d = group(60.0, 20.0, rank = 40)
    private val e = group(50.0)
    private val names = mapOf(a to "a", b to "b", c to "c", d to "d", e to "e", plain to "plain")

    private fun compacted(
        available: Double,
        leading: List<ToolbarEntry>,
        trailing: List<ToolbarEntry> = emptyList(),
    ) = toolbarCompaction(available, leading, trailing, hgap = 2.0, sideGap = 12.0, groupGap = 16.0)

    @ParameterizedTest
    @CsvSource(
        "486, ''", // 20 + 16 + 100 + 16 + 100 + 16 + 80, side gap 12, 60 + 16 + 50: all full on one row
        "485, a", // the lowest rank first: 416
        "416, a",
        "415, b c", // equal ranks together: 296
        "296, b c",
        "295, b c d", // 256
        "256, b c d",
        "100, b c d", // never fits: every compactable group, the rows wrap; e has no compact form
    )
    fun `groups compact in ascending rank, equal ranks together, until the toolbar fits on one row`(
        available: Double,
        expected: String,
    ) {
        val result = compacted(available, listOf(plain, a, b, c), listOf(d, e))

        val wanted = (if (expected.contains('b')) "a " else "") + expected
        assertEquals(wanted.split(' ').filter { it.isNotEmpty() }.toSet(), result.map { names.getValue(it) }.toSet())
    }

    @Test
    fun `without compactable groups nothing compacts, however narrow`() {
        assertEquals(emptySet(), compacted(10.0, listOf(plain, e), listOf(group(40.0))))
    }

    @Test
    fun `a form without managed nodes takes no room`() {
        val emptyCompact = ToolbarEntry(ToolbarUnit(50.0, group = true), null, rank = 10, compactable = true)
        assertEquals(setOf(emptyCompact), compacted(40.0, listOf(emptyCompact)), "compact, it fits in no width")

        val emptyFull = ToolbarEntry(null, ToolbarUnit(30.0, group = true), rank = 10)
        assertEquals(emptySet(), compacted(20.0, listOf(emptyFull, plain)), "full, it takes nothing beside the 20")
        assertEquals(
            emptySet(),
            compacted(10.0, listOf(emptyFull, plain)),
            "a hidden feature stays hidden: not compacted however narrow",
        )
        assertEquals(0.0, emptyFull.narrowestWidth, "no room in either form")
    }

    @Test
    fun `an entry shows the form the compaction chose`() {
        assertEquals(a.compact, a.form(setOf(a)))
        assertEquals(a.full, a.form(setOf(b)))
    }

    @Test
    fun `the full form fits within the rounding tolerance`() {
        val tiny = group(1e-6, 0.5, rank = 10)

        assertEquals(emptySet(), compacted(0.0, listOf(tiny)))
    }

    @Test
    fun `an entry's narrowest width is its compact form's when it has one, else its full minimum width`() {
        assertEquals(30.0, a.narrowestWidth)
        assertEquals(50.0, e.narrowestWidth)
        assertEquals(10.0, ToolbarEntry(ToolbarUnit(40.0, minWidth = 10.0)).narrowestWidth, "a plain node shrinks")
        val emptyCompact = ToolbarEntry(ToolbarUnit(50.0, group = true), null, rank = 10, compactable = true)
        assertEquals(0.0, emptyCompact.narrowestWidth, "a compact form without managed nodes takes no room")
    }
}
