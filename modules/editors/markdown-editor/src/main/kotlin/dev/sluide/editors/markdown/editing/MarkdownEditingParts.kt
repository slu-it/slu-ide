package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markupediting.TextChange
import javafx.scene.Node
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem

/**
 * The Tab, Shift+Tab and Enter of a table (ADR 0206), asked before the lists. Each returns the change to apply, or
 * null when the caret is in no table, so that the list keys and then the editor handle the key.
 */
internal interface TableKeys {
    fun enter(
        text: String,
        selection: IndexRange,
    ): TextChange?

    fun tab(
        text: String,
        selection: IndexRange,
    ): TextChange?

    fun shiftTab(
        text: String,
        selection: IndexRange,
    ): TextChange?
}

/**
 * What later packages add to [MarkdownEditingExtension] (ADR 0206): the table keys, the Table and Image buttons and
 * menu entries (shown only while their hook is set), and menu items of their own. The defaults add nothing.
 *
 * - [insertTable] gets the editor and the node to anchor a popup at: the Table button when called from it, else the
 *   editor's text area (the Table button when the editor has none in a scene).
 * - [insertItems] are more entries of the Insert submenu (e.g. Paste Image…), asked each time the menu shows; Insert
 *   shows while it has any.
 * - [extraMenuItems] are shown in the editor's context menu after the extension's submenus, asked each time it shows.
 */
internal class MarkdownEditingParts(
    val tableKeys: TableKeys? = null,
    val insertTable: ((editor: ExtensibleCodeEditor, anchor: Node) -> Unit)? = null,
    val insertImage: ((editor: ExtensibleCodeEditor) -> Unit)? = null,
    val insertItems: (editor: ExtensibleCodeEditor) -> List<MenuItem> = { emptyList() },
    val extraMenuItems: (editor: ExtensibleCodeEditor, target: EditorMenuTarget) -> List<MenuItem> = { _, _ ->
        emptyList()
    },
)
