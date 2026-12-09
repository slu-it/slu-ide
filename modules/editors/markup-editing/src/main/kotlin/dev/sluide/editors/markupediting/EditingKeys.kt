package dev.sluide.editors.markupediting

import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination

/**
 * The platform rule of the markup editing keys (ADR 0206): on Windows JavaFX reports AltGr as Ctrl+Alt, so a
 * Shortcut+Alt key would take the characters AltGr types (`#`, `{`, `@`, `|` ...); those keys stay in the toolbar and
 * the menus there.
 */
object EditingKeys {
    /** Whether this runs on Windows, where AltGr reaches JavaFX as Ctrl+Alt ([isBound]); [osName] is the platform's. */
    fun runsOnWindows(osName: String? = System.getProperty("os.name")): Boolean =
        osName.orEmpty().startsWith("Windows", ignoreCase = true)

    /** Whether the platform lets [key] be bound: not a key with Alt on [windows]. */
    fun isBound(
        key: KeyCodeCombination,
        windows: Boolean,
    ): Boolean = !(windows && key.alt == KeyCombination.ModifierValue.DOWN)

    /** [key] to show in a tooltip or menu: null where it is not [bound][isBound]. */
    fun shownKey(
        key: KeyCodeCombination,
        windows: Boolean,
    ): KeyCodeCombination? = key.takeIf { isBound(it, windows) }
}
