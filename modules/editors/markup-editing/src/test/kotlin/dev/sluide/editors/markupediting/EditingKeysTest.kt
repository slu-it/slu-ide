package dev.sluide.editors.markupediting

import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class EditingKeysTest {
    private val link = KeyCodeCombination(KeyCode.K, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN)
    private val heading = KeyCodeCombination(KeyCode.DIGIT2, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN)
    private val bold = KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN)

    @Test
    fun `a key is shown only where it is bound`() {
        assertNotNull(EditingKeys.shownKey(link, windows = false))
        assertNull(EditingKeys.shownKey(link, windows = true))
        assertNull(EditingKeys.shownKey(heading, windows = true))
        assertEquals(bold, EditingKeys.shownKey(bold, windows = true))
    }

    @Test
    fun `the platform is Windows by the os name's start, in any case`() {
        assertTrue(EditingKeys.runsOnWindows("Windows 11"))
        assertTrue(EditingKeys.runsOnWindows("WINDOWS"))
        assertFalse(EditingKeys.runsOnWindows("Linux Windows"))
        assertFalse(EditingKeys.runsOnWindows(null))
        assertEquals(System.getProperty("os.name").startsWith("Windows"), EditingKeys.runsOnWindows())
    }
}
