package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.PasteHandler
import dev.sluide.editors.markupediting.EditingKeys
import dev.sluide.editors.markupediting.EditorTarget
import dev.sluide.editors.markupediting.systemClipboardText

private val MARKDOWN_SUFFIXES = listOf(".md", ".markdown", ".mdx")

/** Whether [name] is the name of a Markdown file: `.md`, `.markdown` or `.mdx`, in any case. */
internal fun isMarkdownSource(name: String?): Boolean =
    name != null && MARKDOWN_SUFFIXES.any { name.endsWith(it, ignoreCase = true) }

/**
 * The editing helpers of the Markdown source editor (ADR 0206): the formatting toolbar, the Format and Insert menus,
 * the keys, the smart Enter and Tab of lists, links and the paste of a URL over a selection, for files named `.md`,
 * `.markdown` or `.mdx`. [parts] are what later packages add; [windows] says whether the Shortcut+Alt keys are left
 * unbound ([EditingKeys.isBound]); [clipboardText] reads the clipboard. The handle removes everything again.
 */
internal class MarkdownEditingExtension(
    private val parts: MarkdownEditingParts = MarkdownEditingParts(),
    private val windows: Boolean = EditingKeys.runsOnWindows(),
    private val clipboardText: () -> String? = ::systemClipboardText,
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? {
        if (!isMarkdownSource(editor.file.value.toString())) return null
        val actions = MarkdownActions(EditorTarget(editor), parts.tableKeys, clipboardText)
        val toolbar = MarkdownToolbar(editor, actions, parts, windows)
        val menus = MarkdownMenus(editor, actions, parts, toolbar.tableButton, windows)
        var closed = false
        val handles = mutableListOf<AutoCloseable>()
        handles += editor.addToolbarItems(listOf(toolbar.group))
        editor.addContextMenuItems { target ->
            if (closed) emptyList() else menus.items() + parts.extraMenuItems(editor, target)
        }
        markdownKeyBindings(actions, windows).forEach { (keys, action) ->
            handles += editor.addKeyBinding(keys, false, action)
        }
        handles +=
            editor.addPasteHandler(
                object : PasteHandler {
                    override fun paste(): Boolean = actions.pasteUrl()
                },
            )
        return AutoCloseable {
            closed = true
            handles.asReversed().forEach(AutoCloseable::close)
        }
    }
}
