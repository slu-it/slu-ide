package dev.sluide.editors.markdown.editing

import dev.sluide.editors.markupediting.EditingTarget
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.isUrl
import javafx.scene.control.IndexRange

/**
 * The editing actions of the Markdown source editor (ADR 0206) over an [EditingTarget]: each reads the text and the
 * selection, asks the pure functions of this package for a [TextChange] and applies it. Every action returns whether it
 * handled its trigger: false while the target is not editable and, for the keys, when it does not apply, so that the
 * next handler or the editor runs. [clipboardText] is the plain text of the clipboard, null for none.
 */
internal class MarkdownActions(
    private val target: EditingTarget,
    private val tableKeys: TableKeys? = null,
    private val clipboardText: () -> String?,
) {
    fun inline(style: InlineStyle): Boolean = change { text, selection -> toggleInline(text, selection, style) }

    fun heading(level: Int): Boolean = change { text, selection -> setHeading(text, selection, level) }

    fun block(style: BlockStyle): Boolean = change { text, selection -> toggleBlock(text, selection, style) }

    fun toggleTask(): Boolean = change { text, selection -> toggleTask(text, selection) }

    fun link(): Boolean = change { text, selection -> insertLink(text, selection, clipboardUrl()) }

    fun codeBlock(): Boolean = change { text, selection -> insertCodeBlock(text, selection) }

    fun rule(): Boolean = change { text, selection -> insertRule(text, selection) }

    /** Enter: the table's, else a list's continuation (only without a selection). */
    fun enter(): Boolean =
        change { text, selection ->
            tableKeys?.enter(text, selection)
                ?: if (selection.length == 0) continueList(text, selection.start) else null
        }

    /** Tab, or Shift+Tab with [outdent]: the table's, else the list items' indent. */
    fun tab(outdent: Boolean): Boolean =
        change { text, selection ->
            val table = if (outdent) tableKeys?.shiftTab(text, selection) else tableKeys?.tab(text, selection)
            table ?: indentListItems(text, selection, outdent, target.indentStyle)
        }

    /** A paste of a URL over a selection becomes a link. */
    fun pasteUrl(): Boolean =
        change { text, selection ->
            val url = clipboardUrl()
            // A selected URL is replaced by the pasted one, as the editor does: no link around a link.
            val selected = text.substring(selection.start, selection.end)
            if (url != null && selection.length > 0 && !isUrl(selected)) insertLink(text, selection, url) else null
        }

    /** The clipboard's text when it is one URL, trimmed. */
    private fun clipboardUrl(): String? {
        val text = clipboardText() ?: return null
        val url = text.trim()
        return if (isUrl(url)) url else null
    }

    /** Applies what [make] gives for the text and selection; false for none and while the target is read-only. */
    private fun change(make: (String, IndexRange) -> TextChange?): Boolean {
        if (!target.editable) return false
        val change = make(target.text, target.selection) ?: return false
        return target.apply(change)
    }
}
