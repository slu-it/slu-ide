package dev.sluide.editors.core.code

import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination

/**
 * Handlers an extension added to a code editor (paste, drop), asked in the order added; [failed] logs one that throws,
 * which counts as not handling. Adding the same handler twice adds it twice; each handle removes its own. FX thread.
 */
internal class Handlers<H : Any>(
    private val failed: (H, Exception) -> Unit,
) {
    /** A handler as added: removed by identity, so that each handle of a handler added twice removes its own. */
    private class Entry<H>(
        val handler: H,
    )

    private val entries = mutableListOf<Entry<H>>()

    /** Whether no handler is added. */
    val isEmpty: Boolean get() = entries.isEmpty()

    /** Adds [handler] after the others; closing the handle removes it, closing it twice is harmless. */
    fun add(handler: H): AutoCloseable {
        val entry = Entry(handler)
        entries += entry
        return AutoCloseable { entries.remove(entry) }
    }

    /**
     * Asks the handlers in order until [handles] is true for one, those added or removed meanwhile not counted; whether
     * one was.
     */
    fun handledBy(handles: (H) -> Boolean): Boolean = entries.toList().any { asks(it.handler, handles) }

    private fun asks(
        handler: H,
        handles: (H) -> Boolean,
    ): Boolean =
        try {
            handles(handler)
        } catch (e: Exception) {
            failed(handler, e)
            false
        }
}

/**
 * The key bindings of a code editor (`ExtensibleCodeEditor.addKeyBinding`): those added `first` are asked before all
 * others, each group in the order added. [failed] logs an action that throws, which counts as not handling. FX thread.
 */
internal class KeyBindings(
    failed: (KeyCombination, Exception) -> Unit,
) {
    private class Binding(
        val keys: KeyCombination,
        val action: () -> Boolean,
    )

    private val firstGroup = Handlers<Binding> { binding, e -> failed(binding.keys, e) }
    private val others = Handlers<Binding> { binding, e -> failed(binding.keys, e) }

    /** Adds [action] for [keys], in the group [first] or the other; closing the handle removes it. */
    fun add(
        keys: KeyCombination,
        first: Boolean,
        action: () -> Boolean,
    ): AutoCloseable = (if (first) firstGroup else others).add(Binding(keys, action))

    /** Asks the bindings whose keys [matches] (the press), first group first, until one handles it; whether one did. */
    fun handle(matches: (KeyCombination) -> Boolean): Boolean {
        val handles = { binding: Binding -> matches(binding.keys) && binding.action() }
        return firstGroup.handledBy(handles) || others.handledBy(handles)
    }
}

/** The keys RichTextFX pastes on (`GenericStyledAreaBehavior`): the Paste key, Shortcut+V and Shift+Insert. */
internal val PASTE_KEYS =
    listOf(
        KeyCodeCombination(KeyCode.PASTE),
        KeyCodeCombination(KeyCode.V, KeyCombination.SHORTCUT_DOWN),
        KeyCodeCombination(KeyCode.INSERT, KeyCombination.SHIFT_DOWN),
    )
