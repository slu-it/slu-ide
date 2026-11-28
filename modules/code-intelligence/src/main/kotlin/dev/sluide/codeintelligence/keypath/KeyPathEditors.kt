package dev.sluide.codeintelligence.keypath

import dev.sluide.fileviewers.ExtensibleCodeEditor
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent

/**
 * The key paths of each editor a key path source is attached to (ADR 0197), for the features that act on them (copy,
 * Go to, the preview menu). Each entry is set by [KeyPathFeature] and removed when its handle closes (detach, rename,
 * editor disposed, window closed); nothing else removes it, as each holds its editor. FX thread.
 */
internal object KeyPathEditors {
    private class Entry(
        val keyPaths: KeyPathEditor,
        val previewItems: AutoCloseable,
    )

    private val editors = HashMap<ExtensibleCodeEditor, Entry>()

    /** The key paths of [editor], `null` while no key path source is attached to it. */
    fun of(editor: ExtensibleCodeEditor): KeyPathEditor? = editors[editor]?.keyPaths

    /**
     * Makes [keyPaths] those of [editor] until the handle is closed (unless others took over); the editor's preview
     * answers with the copy submenu meanwhile ([PreviewKeyPathMenu]), [copyToClipboard] being what a choice does.
     */
    fun register(
        editor: ExtensibleCodeEditor,
        keyPaths: KeyPathEditor,
        copyToClipboard: (String) -> Unit = ::copyToSystemClipboard,
    ): AutoCloseable {
        editors[editor]?.let { it.previewItems.close() }
        val entry = Entry(keyPaths, PreviewKeyPathMenu.attach(editor, copyToClipboard))
        editors[editor] = entry
        return AutoCloseable {
            if (editors.remove(editor, entry)) entry.previewItems.close()
        }
    }

    /** How many editors have key paths; for tests, to see that none is left. */
    val size: Int get() = editors.size

    private fun copyToSystemClipboard(text: String) {
        Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString(text) })
    }
}
