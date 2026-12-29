package dev.sluide.editors.area

import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleStringProperty
import javafx.scene.Group
import kotlin.test.Test
import kotlin.test.assertEquals

class TabAttentionTest {
    private val tabs = EditorTabs()
    private val focused = SimpleBooleanProperty(true)
    private val attention = TabAttention(tabs, focused)

    private class Tab(
        name: String,
    ) : EditorTab {
        override val title = SimpleStringProperty(name)
        override val tooltip = name
        override val content = Group()
    }

    private val first = Tab("first")
    private val second = Tab("second")

    /** Opens [first] and [second] on the left side; [second] is the shown one. */
    private fun openBoth() {
        tabs.open(first)
        tabs.open(second)
    }

    @Test
    fun `a tab that is not shown is marked`() {
        openBoth()

        attention.mark(first)

        assertEquals(setOf<EditorTab>(first), attention.marked)
    }

    @Test
    fun `the shown tab of either side is not marked while the window has the focus`() {
        openBoth()
        val right = Tab("right")
        tabs.openOn(right, Side.RIGHT)

        attention.mark(second)
        attention.mark(right)

        assertEquals(emptySet<EditorTab>(), attention.marked)
    }

    @Test
    fun `a shown tab in a window without the focus is marked until the window gets it`() {
        openBoth()
        focused.set(false)
        val right = Tab("right")
        tabs.openOn(right, Side.RIGHT)

        attention.mark(first)
        attention.mark(second)
        attention.mark(right)
        assertEquals(setOf<EditorTab>(first, second, right), attention.marked)

        focused.set(true)

        assertEquals(setOf<EditorTab>(first), attention.marked)
    }

    @Test
    fun `selecting a marked tab clears its mark, in a window without the focus only once it gets it`() {
        openBoth()
        attention.mark(first)

        tabs.select(first)
        assertEquals(emptySet<EditorTab>(), attention.marked)

        focused.set(false)
        attention.mark(second)
        tabs.select(second)
        assertEquals(setOf<EditorTab>(second), attention.marked)

        focused.set(true)
        assertEquals(emptySet<EditorTab>(), attention.marked)
    }

    @Test
    fun `showing a marked tab on the right side clears its mark`() {
        openBoth()
        val right = Tab("right")
        val other = Tab("other")
        tabs.openOn(right, Side.RIGHT)
        tabs.openOn(other, Side.RIGHT)
        attention.mark(right)

        tabs.show(right)

        assertEquals(emptySet<EditorTab>(), attention.marked)
    }

    @Test
    fun `closing a marked tab forgets its mark`() {
        openBoth()
        attention.mark(first)

        tabs.close(first)

        assertEquals(emptySet<EditorTab>(), attention.marked)
    }

    @Test
    fun `a tab that is not open is not marked`() {
        openBoth()

        attention.mark(Tab("elsewhere"))

        assertEquals(emptySet<EditorTab>(), attention.marked)
    }
}
