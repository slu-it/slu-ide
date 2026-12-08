package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.PasteHandler
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange
import javafx.scene.input.Clipboard

/** The plain text of the system clipboard, null when it holds none. */
internal fun systemClipboardText(): String? = Clipboard.getSystemClipboard().string

/** Whether this runs on Windows, where AltGr reaches JavaFX as Ctrl+Alt ([isBound]). */
internal fun runsOnWindows(): Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

private val MARKDOWN_SUFFIXES = listOf(".md", ".markdown", ".mdx")

/** Whether [name] is the name of a Markdown file: `.md`, `.markdown` or `.mdx`, in any case. */
internal fun isMarkdownSource(name: String?): Boolean =
    name != null && MARKDOWN_SUFFIXES.any { name.endsWith(it, ignoreCase = true) }

/** An [ExtensibleCodeEditor] as the target of the actions. */
private class EditorTarget(
    private val editor: ExtensibleCodeEditor,
) : EditingTarget {
    override val text: String get() = editor.text
    override val selection: IndexRange get() = editor.selection
    override val editable: Boolean get() = editor.canApplyEdits
    override val indentStyle: IndentStyle get() = editor.indentStyle

    override fun apply(change: TextChange): Boolean = editor.applyEdits(change.edits, change.selection)
}

/**
 * The editing helpers of the Markdown source editor (ADR 0206): the formatting toolbar, the Format and Insert menus,
 * the keys, the smart Enter and Tab of lists, links and the paste of a URL over a selection, for files named `.md`,
 * `.markdown` or `.mdx`. [parts] are what later packages add; [windows] says whether the Shortcut+Alt keys are left
 * unbound ([isBound]); [clipboardText] reads the clipboard. The handle removes everything again.
 */
internal class MarkdownEditingExtension(
    private val parts: MarkdownEditingParts = MarkdownEditingParts(),
    private val windows: Boolean = runsOnWindows(),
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
