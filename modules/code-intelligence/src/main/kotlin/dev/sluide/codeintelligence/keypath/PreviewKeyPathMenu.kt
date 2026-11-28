package dev.sluide.codeintelligence.keypath

import dev.sluide.codeintelligence.KeyPathCopy
import dev.sluide.codeintelligence.KeyPathPlace
import dev.sluide.fileviewers.EditorMenuTarget
import dev.sluide.fileviewers.ExtensibleCodeEditor
import dev.sluide.textediting.TextPosition
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem

/**
 * The "Copy JSON Path" submenu of a right-click on a node of the editor's preview (ADR 0197): the preview shows the
 * saved file, so its `data-line` fits the editor's text only while the editor is clean.
 */
internal class PreviewKeyPathMenu(
    private val editor: ExtensibleCodeEditor,
    private val copyToClipboard: (String) -> Unit,
) {
    /** The items for [target]: the submenu, or none where no node is (or the text is not indexed at all). */
    fun items(target: EditorMenuTarget): List<MenuItem> {
        val keyPaths = KeyPathEditors.of(editor) ?: return emptyList()
        val dirty = editor.dirty.value
        val fresh = keyPaths.runner.fresh
        val place =
            if (dirty || !fresh) null else firstNonBlankOffset(editor, target.line)?.let(keyPaths::placeAt)
        return listOfNotNull(previewSubmenu(keyPaths.name, dirty, fresh, place, copyToClipboard))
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
 * The offset of the first non-blank character of [line] in [editor]'s text (the line's end when it is blank), `null`
 * for a line the editor does not have.
 */
internal fun firstNonBlankOffset(
    editor: ExtensibleCodeEditor,
    line: Int,
): Int? {
    if (line !in 0 until editor.lineCount) return null
    val text = editor.lineText(line)
    val column = text.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) text.length else it }
    return editor.offsetOf(TextPosition(line, column))
}

/**
 * The submenu for a node: while [dirty] one disabled note (the preview shows the saved file), else while the index is
 * not [fresh] one disabled "(checking…)", else the copies of [place], `null` where there is none.
 */
internal fun previewSubmenu(
    name: String,
    dirty: Boolean,
    fresh: Boolean,
    place: KeyPathPlace?,
    copyToClipboard: (String) -> Unit,
): Menu? {
    val items =
        when {
            dirty -> listOf(note("(save first: the preview shows the saved file)"))
            !fresh -> listOf(note("(checking…)"))
            place == null -> return null
            else -> keyPathCopyItems(place.copies, copyToClipboard)
        }
    return Menu("Copy $name Path").apply { this.items.setAll(items) }
}

private fun note(text: String) = MenuItem(text).apply { isDisable = true }

/**
 * One item per copy: `label   text`, disabled with ` (reason)` after it for a copy that cannot be written; choosing an
 * enabled one passes its text to [copyToClipboard]. The editor's own copy menu can build its items the same way.
 */
internal fun keyPathCopyItems(
    copies: List<KeyPathCopy>,
    copyToClipboard: (String) -> Unit,
): List<MenuItem> =
    copies.map { copy ->
        val text = copy.text
        val label = if (text == null) copy.label else "${copy.label}   $text"
        val reason = copy.disabledReason
        MenuItem(if (reason == null) label else "$label ($reason)").apply {
            if (text == null || reason != null) {
                isDisable = true
            } else {
                setOnAction { copyToClipboard(text) }
            }
        }
    }
