package dev.sluide.editors.markupediting

import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCodeCombination

/**
 * A context menu submenu of a format's editing helpers (ADR 0206, 0212): [label] with the [items] while [editable],
 * else a disabled "label (not editable)" without them (read-only, or locked, e.g. by Read Aloud). [items] is asked
 * only while editable.
 */
fun editingSubmenu(
    label: String,
    editable: Boolean,
    items: () -> List<MenuItem>,
): Menu =
    if (editable) {
        Menu(label).apply { this.items += items() }
    } else {
        Menu("$label (not editable)").apply { isDisable = true }
    }

/**
 * A menu item running [action], with [key] shown as its accelerator: the extension's key bindings take the key, and
 * where [windows] leaves it unbound ([EditingKeys.isBound]) it is not shown either.
 */
fun editingMenuItem(
    label: String,
    key: KeyCodeCombination?,
    windows: Boolean,
    action: () -> Unit,
): MenuItem =
    MenuItem(label).apply {
        accelerator = key?.let { EditingKeys.shownKey(it, windows) }
        setOnAction { action() }
    }
