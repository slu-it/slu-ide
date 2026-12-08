package dev.sluide.editors.core

import javafx.scene.layout.Pane
import javafx.scene.layout.Region
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [ToolbarGroup]'s two forms and its compact state, without a scene; its layout in a toolbar is `WrappingToolbarUiTest`'s. */
class ToolbarGroupTest {
    @Test
    fun `a group has a compact form only with compact nodes`() {
        assertFalse(ToolbarGroup(listOf(Region())).hasCompactForm)
        assertTrue(ToolbarGroup(listOf(Region()), listOf(Region())).hasCompactForm)
    }

    @Test
    fun `the compact state swaps which form's container shows, the nodes keep their own flags`() {
        val full = Region()
        val compact = Region()
        val group = ToolbarGroup(listOf(full), listOf(compact))
        val fullForm = full.parent
        val compactForm = compact.parent
        assertTrue("toolbar-group" in group.styleClass)
        assertTrue("toolbar-group-full" in fullForm.styleClass && "toolbar-group-compact" in compactForm.styleClass)
        assertEquals(listOf(fullForm, compactForm), group.childrenUnmodifiable.toList())

        fun shown() = listOf(fullForm.isVisible, fullForm.isManaged, compactForm.isVisible, compactForm.isManaged)
        assertEquals(listOf(true, true, false, false), shown(), "full at first")

        group.setCompact(true)
        assertTrue(group.compactProperty.get())
        assertEquals(listOf(false, false, true, true), shown())
        assertTrue(full.isVisible && full.isManaged && compact.isVisible && compact.isManaged, "the callers' own")

        group.setCompact(false)
        assertEquals(listOf(true, true, false, false), shown())
    }

    @Test
    fun `without managed nodes a group and a toolbar take no room`() {
        assertEquals(0.0, ToolbarGroup(listOf(Region().apply { isManaged = false })).prefHeight(-1.0))
        assertEquals(0.0, WrappingToolbar().minWidth(-1.0))
    }

    @Test
    fun `a compact group put into a toolbar keeps its state until the toolbar lays it out`() {
        val group = ToolbarGroup(listOf(Region()), listOf(Region()))
        group.setCompact(true)

        WrappingToolbar().leading += group

        assertTrue(group.compactProperty.get(), "only the toolbar's layout decides")
    }

    @Test
    fun `a compact group put into another parent than a toolbar shows its full form`() {
        val group = ToolbarGroup(listOf(Region()), listOf(Region()))
        group.setCompact(true)

        Pane(group)

        assertFalse(group.compactProperty.get())
        assertTrue(
            group.fullNodes
                .first()
                .parent.isVisible,
        )
    }
}
