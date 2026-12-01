package dev.sluide.editors.intelligence

import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination

// The keys of navigation, rename, key paths and formatting (ADR 0146, ADR 0149, ADR 0197, ADR 0198), for the editors'
// bindings and the menu bar.

/** Go to Definition at the caret: Shortcut+B, a key binding of bound editors. */
val GO_TO_DEFINITION_KEYS = KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN)

/** Find Usages at the caret: Alt+F7, a key binding of bound editors. */
val FIND_USAGES_KEYS = KeyCodeCombination(KeyCode.F7, KeyCombination.ALT_DOWN)

/** Back: Shortcut+Alt+Left, the Navigate menu's accelerator only. */
val BACK_KEYS = KeyCodeCombination(KeyCode.LEFT, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN)

/** Forward: Shortcut+Alt+Right, the Navigate menu's accelerator only. */
val FORWARD_KEYS = KeyCodeCombination(KeyCode.RIGHT, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN)

/** Rename the name at the caret: Shift+F6, a key binding of bound editors. */
val RENAME_KEYS = KeyCodeCombination(KeyCode.F6, KeyCombination.SHIFT_DOWN)

/** File Structure: Shortcut+F12, a key binding of bound editors, also the Navigate menu's accelerator. */
val FILE_STRUCTURE_KEYS = KeyCodeCombination(KeyCode.F12, KeyCombination.SHORTCUT_DOWN)

/** Next Problem: F2, a key binding of every editor code intelligence extends, also the Navigate menu's accelerator. */
val NEXT_PROBLEM_KEYS = KeyCodeCombination(KeyCode.F2)

/** Previous Problem: Shift+F2, bound and shown as [NEXT_PROBLEM_KEYS] is. */
val PREVIOUS_PROBLEM_KEYS = KeyCodeCombination(KeyCode.F2, KeyCombination.SHIFT_DOWN)

/** Go to Symbol: Shortcut+Alt+Shift+O, the Navigate menu's accelerator only (it acts window-wide). */
val GO_TO_SYMBOL_KEYS =
    KeyCodeCombination(KeyCode.O, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN, KeyCombination.SHIFT_DOWN)

/**
 * Copy the key path at the caret in the default notation: Shortcut+Alt+Shift+C, a key binding of editors with a key
 * path source (ADR 0197).
 */
val COPY_KEY_PATH_KEYS =
    KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN, KeyCombination.SHIFT_DOWN)

/** Go to a key path: Shortcut+Alt+Shift+G, a key binding of editors with a key path source (ADR 0197). */
val GO_TO_KEY_PATH_KEYS =
    KeyCodeCombination(KeyCode.G, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN, KeyCombination.SHIFT_DOWN)

/**
 * Reformat: Shortcut+Alt+L, a key binding of editors whose format source offers it, also the Code menu's accelerator
 * (ADR 0198).
 */
val REFORMAT_KEYS = KeyCodeCombination(KeyCode.L, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN)
