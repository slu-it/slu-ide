package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.EditingTarget
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.isUrl
import javafx.scene.control.IndexRange

/**
 * The editing actions of the AsciiDoc source editor (ADR 0212) over an [EditingTarget]: each reads the text and the
 * selection, asks the pure functions of this package for a [TextChange] and applies it. Every action returns whether it
 * handled its trigger: false while the target is not editable and, for the keys, when it does not apply, so that the
 * next handler or the editor runs. [clipboardText] is the plain text of the clipboard, null for none; [askLanguage] asks
 * for the language of a source block, null when cancelled; [parts] are the Enter and Tab hooks of later packages.
 */
internal class AsciidocActions(
    private val target: EditingTarget,
    private val parts: AsciidocEditingParts = AsciidocEditingParts(),
    private val clipboardText: () -> String?,
    private val askLanguage: () -> String?,
) {
    fun inline(style: InlineStyle): Boolean = change { text, selection -> toggleInline(text, selection, style) }

    /** A section [level] 1..5 (`==` to `======`), or a paragraph with 0. */
    fun sectionLevel(level: Int): Boolean =
        change { text, selection -> setSection(text, selection, if (level == 0) 0 else level + 1) }

    fun documentTitle(): Boolean = change { text, selection -> setSection(text, selection, 1) }

    fun block(style: BlockStyle): Boolean = change { text, selection -> toggleBlock(text, selection, style) }

    fun toggleChecklist(): Boolean = change { text, selection -> toggleChecklist(text, selection) }

    fun quote(): Boolean = change { text, selection -> toggleQuote(text, selection) }

    fun link(): Boolean = change { text, selection -> insertLink(text, selection, clipboardUrl()) }

    fun codeBlock(): Boolean = change { text, selection -> insertCodeBlock(text, selection) }

    /** Asks for the language first (not while the target cannot be edited); Cancel inserts nothing. */
    fun sourceBlock(): Boolean {
        if (!target.editable) return false
        val language = askLanguage() ?: return false
        return change { text, selection -> insertSourceBlock(text, selection, language) }
    }

    fun admonition(kind: Admonition): Boolean = change { text, selection -> insertAdmonition(text, selection, kind) }

    fun sidebar(): Boolean = change { text, selection -> insertSidebar(text, selection) }

    fun example(): Boolean = change { text, selection -> insertExample(text, selection) }

    fun rule(): Boolean = change { text, selection -> insertRule(text, selection) }

    /** Enter: the table hook's change, else the list hook's. */
    fun enter(): Boolean =
        change { text, selection ->
            parts.tableKeys?.enter(text, selection) ?: parts.listKeys?.enter(text, selection)
        }

    /** Tab, or Shift+Tab with [outdent]: the table hook's change, else the list hook's. */
    fun tab(outdent: Boolean): Boolean =
        change { text, selection ->
            parts.tableKeys?.tab(text, selection, outdent) ?: parts.listKeys?.tab(text, selection, outdent)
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
        val text = clipboardText()?.trim()
        return text?.takeIf(::isUrl)
    }

    /** Applies what [make] gives for the text and selection; false for none and while the target is read-only. */
    private fun change(make: (String, IndexRange) -> TextChange?): Boolean {
        if (!target.editable) return false
        val change = make(target.text, target.selection) ?: return false
        return target.apply(change)
    }
}
