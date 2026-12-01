package dev.sluide.editors.intelligence.format

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.ui.hasFocus

/**
 * The editors of one window with a format source and the one that has the focus, for the Code menu. Each window's
 * [FormatFeature] has its own, so another window's editor, whose focus owner survives its window's deactivation, is
 * never found. FX thread.
 */
internal class FormatNavigations {
    private val all = LinkedHashMap<ExtensibleCodeEditor, FormatEditor>()

    /** Whether an editor's text area is the focus owner of its scene; tests without a scene replace it. */
    var isFocused: (ExtensibleCodeEditor) -> Boolean = ::hasFocus

    /** Makes [formats] the one of [editor] until the handle is closed. */
    fun register(
        editor: ExtensibleCodeEditor,
        formats: FormatEditor,
    ): AutoCloseable {
        all[editor] = formats
        return AutoCloseable { all.remove(editor, formats) }
    }

    /** Runs [action] in the focused editor; `false` without one whose source offers it. */
    fun format(action: FormatAction): Boolean = offering(action)?.run(action) ?: false

    /** Why [action] cannot run now, `null` if it can. */
    fun blocker(action: FormatAction): String? {
        val formats = offering(action) ?: return "No editor that can ${action.verb.lowercase()} has the focus"
        return if (formats.canApply) null else "The file is read-only"
    }

    /** The label of [action] for the focused editor's selection; the "File" form without such an editor. */
    fun label(action: FormatAction): String = formatLabel(action, offering(action)?.hasSelection ?: false)

    /** The focused editor's actions if its source offers [action]. */
    private fun offering(action: FormatAction): FormatEditor? =
        all.entries
            .firstOrNull { isFocused(it.key) }
            ?.value
            ?.takeIf { action in it.actions }
}
