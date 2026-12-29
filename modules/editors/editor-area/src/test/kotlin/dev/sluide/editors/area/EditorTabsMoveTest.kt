package dev.sluide.editors.area

import javafx.collections.ListChangeListener
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** Moves of [EditorTabs] from one side to the other ([EditorTabs.moveTo]). */
internal class EditorTabsMoveTest : EditorTabsFixture() {
    @Test
    fun `each side's other side is the one it is not`() {
        assertEquals(Side.RIGHT, Side.LEFT.other)
        assertEquals(Side.LEFT, Side.RIGHT.other)
    }

    @ParameterizedTest(name = "moving {0} with {1} selected leaves {2} selected on the left")
    @CsvSource("b, b, c", "c, c, b", "a, b, b")
    fun `moving a tab to the other side is a permutation that selects it there`(
        moved: String,
        selectedBefore: String,
        selectedAfter: String,
    ) {
        val opened = sides(listOf("a", "b", "c"), listOf("r"))
        tabs.select(opened.getValue(selectedBefore))
        val tab = opened.getValue(moved)

        val changes = listChanges { tabs.moveTo(tab, Side.RIGHT) }

        assertEquals(listOf("permutation"), changes, "not a close and an open")
        assertEquals(listOf("r", moved), names(Side.RIGHT))
        assertEquals(names(Side.LEFT) + names(Side.RIGHT), names())
        assertSame(tab, tabs.selected.get())
        assertEquals(Side.RIGHT, tabs.current.get())
        assertEquals(selectedAfter, selectedName(Side.LEFT))
        assertEquals(0, tab.disposed)
    }

    @Test
    fun `a move by the app shows the tab on the other side and keeps the current side`() {
        val opened = sides(listOf("a", "b"), listOf("r"))
        tabs.select(opened.getValue("b"))

        tabs.moveTo(opened.getValue("a"), Side.RIGHT, makeCurrent = false)

        assertEquals("a", selectedName(Side.RIGHT))
        assertEquals(Side.LEFT, tabs.current.get())
        assertSame(opened.getValue("b"), tabs.selected.get())
    }

    @Test
    fun `a tab moves to the other side at a position, never to its own side`() {
        val opened = sides(listOf("a", "b"), listOf("x", "y"))

        tabs.moveTo(opened.getValue("a"), Side.RIGHT, 1)
        assertEquals(listOf("x", "a", "y"), names(Side.RIGHT))
        tabs.moveTo(opened.getValue("y"), Side.LEFT, 0)
        assertEquals(listOf("y", "b", "x", "a"), names())
        assertEquals(Side.LEFT, tabs.current.get())

        assertFailsWith<IllegalArgumentException> { tabs.moveTo(opened.getValue("b"), Side.LEFT) }
        assertFailsWith<IllegalArgumentException> { tabs.moveTo(opened.getValue("b"), Side.RIGHT, 3) }
        assertFailsWith<IllegalArgumentException> { tabs.moveTo(DisposableTab("other"), Side.RIGHT) }
    }

    @Test
    fun `the only tab stays on the left side when it is moved to the right`() {
        val only = DisposableTab("only").also(tabs::open)
        val notified = mutableListOf<String>()
        tabs.tabsOf(Side.LEFT).addListener(ListChangeListener { notified += "left" })
        tabs.split.addListener { _ -> notified += "split" }

        val changes = listChanges { tabs.moveTo(only, Side.RIGHT) }

        assertEquals(emptyList(), changes)
        assertEquals(emptyList<String>(), notified, "not opened and collapsed again")
        assertEquals(Side.LEFT, tabs.sideOf(only))
        assertSame(only, tabs.selected.get())
    }

    @Test
    fun `a listener that makes a side current while a move is published does not undo the move's current side`() {
        // The right side is current with r selected; b, selected on the left, moves there and a takes its place.
        val b = sides(listOf("a", "b"), listOf("r")).getValue("b")
        // As a side's pane does when its selection changes and it takes the focus.
        tabs.selectedOf(Side.LEFT).addListener { _ -> tabs.makeCurrent(Side.LEFT) }
        val values = mutableListOf<String?>()
        tabs.selected.addListener { _, _, tab -> values += tab?.title?.value }

        tabs.moveTo(b, Side.RIGHT)

        assertEquals(Side.RIGHT, tabs.current.get())
        assertSame(b, tabs.selected.get())
        assertEquals(listOf<String?>("b"), values)
    }
}
