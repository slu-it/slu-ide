package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.ui.hasFocus

/**
 * The [ProblemNavigation] of every editor of a window, bound or not, and the one that has the focus, for the Navigate
 * menu's Next and Previous Problem. Every attached editor is listed here, so [focusedEditor] also serves the Code menu,
 * which asks which editor has the focus whatever it shows. FX thread.
 */
internal class ProblemNavigations {
    private val all = LinkedHashMap<ExtensibleCodeEditor, ProblemNavigation>()

    /** Whether an editor's text area is the focus owner of its scene; tests without a scene replace it. */
    var isFocused: (ExtensibleCodeEditor) -> Boolean = ::hasFocus

    /** Gives [editor] F2 and Shift+F2 until the handle is closed. */
    fun attach(editor: ExtensibleCodeEditor): AutoCloseable {
        val navigation = ProblemNavigation(editor)
        all[editor] = navigation
        return AutoCloseable {
            all.remove(editor, navigation)
            navigation.close()
        }
    }

    /** Next Problem in the focused editor; `false` without one that has a diagnostics owner. */
    fun next(): Boolean = focused()?.next() ?: false

    /** Previous Problem in the focused editor; `false` without one that has a diagnostics owner. */
    fun previous(): Boolean = focused()?.previous() ?: false

    /** The attached editor that has the focus, with or without a diagnostics owner. */
    fun focusedEditor(): ExtensibleCodeEditor? = all.keys.firstOrNull(isFocused)

    /** Why Next and Previous Problem cannot act now, `null` if they can. */
    fun blocker(): String? = if (focused() != null) null else "no editor with problems checked"

    private fun focused(): ProblemNavigation? =
        all.entries.firstOrNull { isFocused(it.key) && it.value.hasOwner }?.value
}
