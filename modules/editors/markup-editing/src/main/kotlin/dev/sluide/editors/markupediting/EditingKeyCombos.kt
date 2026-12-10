package dev.sluide.editors.markupediting

import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination

/**
 * The key combinations that every markup format's editing helpers share (ADR 0206, 0211, 0212): the tooltips and menu
 * items show them, the format's extension binds them (Shortcut+Alt ones not on Windows, see [EditingKeys.isBound]).
 * What a key does is the format's: [heading] is a Markdown heading or an AsciiDoc section level.
 */
object EditingKeyCombos {
    private val SHORTCUT = KeyCombination.SHORTCUT_DOWN
    private val ALT = KeyCombination.ALT_DOWN
    private val SHIFT = KeyCombination.SHIFT_DOWN

    val BOLD = KeyCodeCombination(KeyCode.B, SHORTCUT)
    val ITALIC = KeyCodeCombination(KeyCode.I, SHORTCUT)
    val STRIKETHROUGH = KeyCodeCombination(KeyCode.X, SHORTCUT, SHIFT)
    val CODE = KeyCodeCombination(KeyCode.E, SHORTCUT)
    val LINK = KeyCodeCombination(KeyCode.K, SHORTCUT, ALT)
    val TOGGLE_TASK = KeyCodeCombination(KeyCode.T, SHORTCUT, ALT)

    private val DIGITS =
        listOf(
            KeyCode.DIGIT0,
            KeyCode.DIGIT1,
            KeyCode.DIGIT2,
            KeyCode.DIGIT3,
            KeyCode.DIGIT4,
            KeyCode.DIGIT5,
            KeyCode.DIGIT6,
        )

    /** The key of a heading [level] (1..6), or of a paragraph with 0. */
    fun heading(level: Int) = KeyCodeCombination(DIGITS[level], SHORTCUT, ALT)
}
