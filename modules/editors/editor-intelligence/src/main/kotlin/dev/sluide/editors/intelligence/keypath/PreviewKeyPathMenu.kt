package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.KeyPathPlace
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem

/**
 * The "Copy JSON Path" submenu of a right-click on a node of the editor's preview (ADR 0197): its `data-offset`s fit
 * the editor's text only while the page is current (its text is the editor's: saved, or caught up by the live preview,
 * ADR 0209), whether or not the editor is dirty.
 */
internal class PreviewKeyPathMenu(
    private val editor: ExtensibleCodeEditor,
    private val copyToClipboard: (String) -> Unit,
) {
    /**
     * The items for the node at [offset] of the page's text, which [current] says is the editor's: the submenu, or
     * none where no node is.
     */
    fun items(
        offset: Int,
        current: Boolean,
    ): List<MenuItem> {
        val keyPaths = KeyPathEditors.of(editor) ?: return emptyList()
        val fresh = keyPaths.runner.fresh
        // `placeAt` is null while the index is stale; [previewSubmenu] ignores the place while the page is not current.
        return listOfNotNull(previewSubmenu(keyPaths.name, current, fresh, keyPaths.placeAt(offset), copyToClipboard))
    }

    companion object {
        /** Adds the preview items to [editor] until the handle is closed; they ask [KeyPathEditors] for its paths. */
        fun attach(
            editor: ExtensibleCodeEditor,
            copyToClipboard: (String) -> Unit,
        ): AutoCloseable {
            val menu = PreviewKeyPathMenu(editor, copyToClipboard)
            return editor.addPreviewMenuItems(menu::items)
        }
    }
}

/**
 * The submenu for a node: while the page is not [current] one disabled note (its offsets are not the editor's), else
 * the copy choices of [place] as [copyChoices] gives them (while the index is not [fresh] one disabled
 * `(checking…)`), `null` where there is no place.
 */
internal fun previewSubmenu(
    name: String,
    current: Boolean,
    fresh: Boolean,
    place: KeyPathPlace?,
    copyToClipboard: (String) -> Unit,
): Menu? {
    val items =
        when {
            !current -> listOf(note("(the preview does not show the current text)"))
            place == null && fresh -> return null
            else -> copyChoices(place, fresh).map { choice -> choiceItem(choice, copyToClipboard) }
        }
    return Menu("Copy $name Path").apply { this.items.setAll(items) }
}

private fun note(text: String) = MenuItem(text).apply { isDisable = true }

private fun choiceItem(
    choice: CopyChoice,
    copyToClipboard: (String) -> Unit,
) = MenuItem(choice.label).apply {
    val text = choice.text
    if (text == null) isDisable = true else setOnAction { copyToClipboard(text) }
}
