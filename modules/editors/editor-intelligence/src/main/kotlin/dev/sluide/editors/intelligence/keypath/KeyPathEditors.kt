package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor

/**
 * The key paths of each editor a key path source is attached to (ADR 0197), for the features that act on them (copy,
 * Go to, the preview menu). Each entry is set by [KeyPathFeature] and removed when its handle closes (detach, rename,
 * editor disposed, window closed); nothing else removes it, as each holds its editor. FX thread.
 */
internal object KeyPathEditors {
    private val editors = HashMap<ExtensibleCodeEditor, KeyPathEditor>()

    /** The key paths of [editor], `null` while no key path source is attached to it. */
    fun of(editor: ExtensibleCodeEditor): KeyPathEditor? = editors[editor]

    /** Makes [keyPaths] those of [editor] until the handle is closed (unless others took over). */
    fun register(
        editor: ExtensibleCodeEditor,
        keyPaths: KeyPathEditor,
    ): AutoCloseable {
        editors[editor] = keyPaths
        return AutoCloseable { editors.remove(editor, keyPaths) }
    }

    /** How many editors have key paths; for tests, to see that none is left. */
    val size: Int get() = editors.size
}
