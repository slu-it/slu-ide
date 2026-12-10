package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.PasteHandler
import dev.sluide.editors.markupediting.EditingKeys
import dev.sluide.editors.markupediting.EditorTarget
import dev.sluide.editors.markupediting.systemClipboardText

private val ASCIIDOC_SUFFIXES = listOf(".adoc", ".asciidoc")

/** Whether [name] is the name of an AsciiDoc file: `.adoc` or `.asciidoc`, in any case. */
internal fun isAsciidocSource(name: String?): Boolean =
    name != null && ASCIIDOC_SUFFIXES.any { name.endsWith(it, ignoreCase = true) }

/**
 * The editing helpers of the AsciiDoc source editor (ADR 0212): the formatting toolbar, the Format and Insert menus,
 * the keys and the paste of a URL over a selection, for files named `.adoc` or `.asciidoc`. [parts] are what later
 * packages add; [windows] says whether the Shortcut+Alt keys are left unbound ([EditingKeys.isBound]); [clipboardText]
 * reads the clipboard; [askLanguage] asks for the language of a source block (null when cancelled) and is a seam
 * because a real dialog blocks the FX thread in tests. The handle removes everything again.
 */
internal class AsciidocEditingExtension(
    private val parts: AsciidocEditingParts = AsciidocEditingParts(),
    private val windows: Boolean = EditingKeys.runsOnWindows(),
    private val clipboardText: () -> String? = ::systemClipboardText,
    private val askLanguage: (ExtensibleCodeEditor) -> String? = ::askSourceLanguage,
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? {
        if (!isAsciidocSource(editor.file.value.toString())) return null
        val actions = AsciidocActions(EditorTarget(editor), parts, clipboardText) { askLanguage(editor) }
        val toolbar = AsciidocToolbar(editor, actions, parts, windows)
        val menus = AsciidocMenus(editor, actions, parts, toolbar.tableButton, windows)
        var closed = false
        val handles = mutableListOf<AutoCloseable>()
        handles += editor.addToolbarItems(listOf(toolbar.group))
        editor.addContextMenuItems { target ->
            if (closed) emptyList() else menus.items() + parts.extraMenuItems(editor, target)
        }
        asciidocKeyBindings(actions, parts, windows).forEach { (keys, action) ->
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
