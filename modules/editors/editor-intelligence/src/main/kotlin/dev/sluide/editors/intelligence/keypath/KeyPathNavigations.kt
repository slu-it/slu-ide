package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.ui.hasFocus

/**
 * The editors of one window with key paths and the one that has the focus, for the Navigate menu's Go to Path. Each
 * window's [KeyPathFeature] has its own, so another window's editor, whose focus owner survives its window's
 * deactivation, is never found. FX thread.
 */
internal class KeyPathNavigations {
    private val all = LinkedHashMap<ExtensibleCodeEditor, KeyPathEditor>()

    /** Whether an editor's text area is the focus owner of its scene; tests without a scene replace it. */
    var isFocused: (ExtensibleCodeEditor) -> Boolean = ::hasFocus

    /** Makes [keyPaths] the one of [editor] until the handle is closed. */
    fun register(
        editor: ExtensibleCodeEditor,
        keyPaths: KeyPathEditor,
    ): AutoCloseable {
        all[editor] = keyPaths
        return AutoCloseable { all.remove(editor, keyPaths) }
    }

    /** Opens the Go to field in the focused editor; `false` without one that has a key path source. */
    fun goTo(): Boolean = focused()?.onGoTo?.invoke() ?: false

    /** Why Go to Path cannot act now, `null` if it can. */
    fun blocker(): String? = if (focused() != null) null else "no editor with key paths focused"

    private fun focused(): KeyPathEditor? = all.entries.firstOrNull { isFocused(it.key) }?.value
}
