package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.ui.hasFocus

/**
 * The editors of one window with a symbol source and the one that has the focus, for the Navigate menu's Go to
 * Definition and Find Usages, Back and Forward, and the preview of their texts (ADR 0201). Each window's
 * [SymbolSourceFeature] has its own, so another window's editor, whose focus owner survives its window's deactivation,
 * is never found. FX thread.
 */
internal class SymbolNavigations {
    private val all = LinkedHashMap<ExtensibleCodeEditor, SourceNavigation>()

    /** Whether an editor's text area is the focus owner of its scene; tests without a scene replace it. */
    var isFocused: (ExtensibleCodeEditor) -> Boolean = ::hasFocus

    /** Makes [navigation] the one of [editor] until the handle is closed. */
    fun register(
        editor: ExtensibleCodeEditor,
        navigation: SourceNavigation,
    ): AutoCloseable {
        all[editor] = navigation
        return AutoCloseable { all.remove(editor, navigation) }
    }

    /** The editors with a symbol source. */
    val editors: Collection<ExtensibleCodeEditor> get() = all.keys

    /** The editor with a symbol source that has the focus, `null` if the focus is elsewhere. */
    fun focused(): ExtensibleCodeEditor? = all.keys.firstOrNull(isFocused)

    /** Go to Definition at the caret of the focused editor; `false` without one. */
    fun goToDefinition(): Boolean = atCaret(SourceNavigation::goToDefinition)

    /** Find Usages at the caret of the focused editor; `false` without one. */
    fun findUsages(): Boolean = atCaret(SourceNavigation::findUsages)

    /** Why Go to Definition and Find Usages cannot act now, `null` if they can. */
    fun blocker(): String? = if (focused() != null) null else "no code editor focused"

    private fun atCaret(action: SourceNavigation.(Int) -> Unit): Boolean {
        val editor = focused() ?: return false
        all.getValue(editor).action(editor.caretOffset)
        return true
    }
}
