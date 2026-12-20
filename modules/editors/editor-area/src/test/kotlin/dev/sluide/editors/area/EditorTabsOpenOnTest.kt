package dev.sluide.editors.area

import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleStringProperty
import javafx.collections.ListChangeListener
import javafx.scene.Group
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** Tabs the app opens on a side or selects without changing the current side (the Tests tab, ADR 0217). */
class EditorTabsOpenOnTest {
    private val tabs = EditorTabs()

    private class Tab(
        name: String,
    ) : EditorTab {
        override val closeRequested = SimpleBooleanProperty(false)
        override val title = SimpleStringProperty(name)
        override val tooltip = name
        override val content = Group()
    }

    private fun opened(vararg names: String) = names.map { Tab(it).also(tabs::open) }

    private fun names(side: Side) = tabs.tabsOf(side).map { it.title.value }

    @Test
    fun `a tab opened on the right opens that side and is selected there, the left side stays current`() {
        val (a, _) = opened("a", "b")
        tabs.select(a)
        val tests = Tab("Tests")

        tabs.openOn(tests, Side.RIGHT)

        assertEquals(listOf("a", "b"), names(Side.LEFT))
        assertEquals(listOf("Tests"), names(Side.RIGHT))
        assertEquals(listOf("a", "b", "Tests"), tabs.tabs.map { it.title.value })
        assertEquals(true, tabs.split.get())
        assertSame(tests, tabs.selectedOf(Side.RIGHT).get())
        assertSame(a, tabs.selectedOf(Side.LEFT).get())
        assertEquals(Side.LEFT, tabs.current.get())
        assertSame(a, tabs.selected.get())
    }

    @Test
    fun `a tab opened on the left goes to the end of it, before the right side's, and the right side stays current`() {
        val (_, b) = opened("a", "b")
        tabs.moveTo(b, Side.RIGHT)
        val tests = Tab("Tests")

        tabs.openOn(tests, Side.LEFT)

        assertEquals(listOf("a", "Tests"), names(Side.LEFT))
        assertEquals(listOf("a", "Tests", "b"), tabs.tabs.map { it.title.value })
        assertSame(tests, tabs.selectedOf(Side.LEFT).get())
        assertEquals(Side.RIGHT, tabs.current.get())
        assertSame(b, tabs.selected.get())
    }

    @Test
    fun `a tab opened on the right without left tabs opens on the left, the only side`() {
        val tests = Tab("Tests")

        tabs.openOn(tests, Side.RIGHT)

        assertEquals(listOf("Tests"), names(Side.LEFT))
        assertEquals(false, tabs.split.get())
        assertSame(tests, tabs.selected.get())
    }

    @Test
    fun `an added tab is reported as one addition at its place`() {
        opened("a")
        val added = mutableListOf<String>()
        tabs.tabs.addListener(
            ListChangeListener { change ->
                while (change.next()) {
                    if (change.wasAdded()) added += "${change.from} ${change.addedSubList.map { it.title.value }}"
                }
            },
        )

        tabs.openOn(Tab("Tests"), Side.RIGHT)

        assertEquals(listOf("1 [Tests]"), added)
    }

    @Test
    fun `a tab cannot be opened on a side twice`() {
        val tests = Tab("Tests")
        tabs.openOn(tests, Side.RIGHT)

        val refused = assertFailsWith<IllegalArgumentException> { tabs.openOn(tests, Side.LEFT) }
        assertEquals("Already open: Tests", refused.message)
        assertEquals(listOf("Tests"), names(Side.LEFT))
    }

    @Test
    fun `a tab opened on a side closes when it asks to`() {
        opened("a")
        val tests = Tab("Tests")
        tabs.openOn(tests, Side.RIGHT)

        tests.closeRequested.set(true)

        assertEquals(listOf("a"), tabs.tabs.map { it.title.value })
    }

    @Test
    fun `showing a tab selects it on its side without making that side current`() {
        val (a, b, c) = opened("a", "b", "c")
        tabs.moveTo(b, Side.RIGHT)
        tabs.moveTo(c, Side.RIGHT)
        tabs.select(a)

        tabs.show(b)

        assertSame(b, tabs.selectedOf(Side.RIGHT).get())
        assertEquals(Side.LEFT, tabs.current.get())
        assertSame(a, tabs.selected.get())
    }
}
