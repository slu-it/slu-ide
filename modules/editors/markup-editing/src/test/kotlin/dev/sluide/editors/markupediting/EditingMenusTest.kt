package dev.sluide.editors.markupediting

import javafx.scene.control.MenuItem
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class EditingMenusTest {
    @Test
    fun `an editable submenu has the items it is asked for`() {
        val menu = editingSubmenu("Format", editable = true) { listOf(MenuItem("a"), MenuItem("b")) }

        assertEquals("Format", menu.text)
        assertFalse(menu.isDisable)
        assertEquals(listOf("a", "b"), menu.items.map { it.text })
    }

    @Test
    fun `a submenu that cannot be edited is disabled, says so and does not ask for items`() {
        var asked = false
        val menu =
            editingSubmenu("Format", editable = false) {
                asked = true
                listOf(MenuItem("a"))
            }

        assertEquals("Format (not editable)", menu.text)
        assertTrue(menu.isDisable)
        assertTrue(menu.items.isEmpty())
        assertFalse(asked)
    }

    @Test
    fun `a menu item runs its action and shows its key where it is bound`() {
        var runs = 0
        val item = editingMenuItem("Bold", EditingKeyCombos.BOLD, windows = false) { runs++ }

        assertEquals("Bold", item.text)
        assertEquals(EditingKeyCombos.BOLD, item.accelerator)
        item.fire()
        assertEquals(1, runs)
    }

    @Test
    fun `a menu item has no key without one, nor where the key is unbound`() {
        assertNull(editingMenuItem("Plain", null, windows = false) {}.accelerator)
        assertNull(editingMenuItem("Link", EditingKeyCombos.LINK, windows = true) {}.accelerator)
        assertEquals(
            EditingKeyCombos.BOLD,
            editingMenuItem("Bold", EditingKeyCombos.BOLD, windows = true) {}.accelerator,
        )
    }
}
