package dev.sluide.editors.markupediting

import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals

internal class EditingKeyCombosTest {
    private val shortcut = KeyCombination.SHORTCUT_DOWN
    private val alt = KeyCombination.ALT_DOWN
    private val shift = KeyCombination.SHIFT_DOWN

    @Test
    fun `the formatting keys are Shortcut with a letter`() {
        assertEquals(KeyCodeCombination(KeyCode.B, shortcut), EditingKeyCombos.BOLD)
        assertEquals(KeyCodeCombination(KeyCode.I, shortcut), EditingKeyCombos.ITALIC)
        assertEquals(KeyCodeCombination(KeyCode.X, shortcut, shift), EditingKeyCombos.STRIKETHROUGH)
        assertEquals(KeyCodeCombination(KeyCode.E, shortcut), EditingKeyCombos.CODE)
    }

    @Test
    fun `link and toggle task are Shortcut+Alt keys`() {
        assertEquals(KeyCodeCombination(KeyCode.K, shortcut, alt), EditingKeyCombos.LINK)
        assertEquals(KeyCodeCombination(KeyCode.T, shortcut, alt), EditingKeyCombos.TOGGLE_TASK)
    }

    @ParameterizedTest(name = "level {0}")
    @ValueSource(ints = [0, 1, 2, 3, 4, 5, 6])
    fun `a heading level is Shortcut+Alt and its digit`(level: Int) {
        assertEquals(
            KeyCodeCombination(KeyCode.valueOf("DIGIT$level"), shortcut, alt),
            EditingKeyCombos.heading(level),
        )
    }
}
