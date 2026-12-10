package dev.sluide.editors.core.code

import dev.sluide.editors.core.StatusMetric
import javafx.collections.FXCollections
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The check items of the status line's menu ([StatusLineMenuItems]) over a set of hidden metrics; no display: menu
 * items are no nodes. That a right-click opens them is `StatusLineUiTest`'s.
 */
class StatusLineMenuItemsTest {
    private val hidden = FXCollections.observableSet(StatusMetric.LINE_ENDINGS)
    private val told = mutableListOf<Set<StatusMetric>>()

    @Test
    fun `one item per metric in their order, checked while not hidden`() {
        val menu = StatusLineMenuItems(hidden) { told += it }

        assertEquals(
            listOf("Caret Position", "Words", "Characters", "Lines", "File Size", "Encoding", "Line Endings"),
            menu.items.map { it.text },
        )
        assertEquals(listOf(true, true, true, true, true, true, false), menu.items.map { it.isSelected })
        assertEquals(listOf(setOf(StatusMetric.LINE_ENDINGS)), told, "told the hidden ones at once")
    }

    @Test
    fun `unchecking an item hides its metric, checking shows it again`() {
        val menu = StatusLineMenuItems(hidden) { told += it }

        // As a click does through the menu's skin.
        menu.items[3].isSelected = false
        assertEquals(setOf(StatusMetric.LINES, StatusMetric.LINE_ENDINGS), hidden)
        menu.items[6].isSelected = true

        assertEquals(setOf(StatusMetric.LINES), hidden)
        assertEquals(setOf(StatusMetric.LINES), told.last())
    }

    @Test
    fun `a change elsewhere checks the items again, until disposed`() {
        val menu = StatusLineMenuItems(hidden) { told += it }

        hidden += StatusMetric.CARET
        assertEquals(false, menu.items[0].isSelected)
        assertEquals(setOf(StatusMetric.CARET, StatusMetric.LINE_ENDINGS), told.last())
        hidden.clear()
        assertEquals(true, menu.items.all { it.isSelected })
        val tellings = told.size

        menu.dispose()
        hidden += StatusMetric.WORDS

        assertEquals(true, menu.items[1].isSelected)
        assertEquals(tellings, told.size)
    }
}
