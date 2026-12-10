package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markupediting.TextChange
import javafx.scene.Node
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem

/**
 * The Enter and Tab keys of a part of the editing helpers (ADR 0212): a table's, a list's. Each returns the change to
 * apply, or null when the caret is not in what it handles ("not mine"), so that the next part and then the editor
 * handle the key.
 */
internal interface EditingKeysHook {
    fun enter(
        text: String,
        selection: IndexRange,
    ): TextChange?

    fun tab(
        text: String,
        selection: IndexRange,
        outdent: Boolean,
    ): TextChange?
}

/**
 * What later packages add to [AsciidocEditingExtension] (ADR 0212); the defaults add nothing.
 *
 * - [tableKeys] (asked first) and [listKeys] (asked second): Enter, Tab and Shift+Tab; each key is bound only while a
 *   hook is set, and falls through to the editor when all hooks return null.
 * - [insertTable] gets the editor and the node to anchor a popup at: the Table button when called from it, else the
 *   editor's text area (the Table button when the editor has none in a scene); the Table button and Insert item show
 *   only while it is set. [insertImage] likewise for Image.
 * - [insertItems] are more entries of the Insert submenu, asked each time the menu shows.
 * - [extraMenuItems] are shown in the editor's context menu after the extension's submenus, asked each time it shows.
 */
internal class AsciidocEditingParts(
    val tableKeys: EditingKeysHook? = null,
    val listKeys: EditingKeysHook? = null,
    val insertTable: ((editor: ExtensibleCodeEditor, anchor: Node) -> Unit)? = null,
    val insertImage: ((editor: ExtensibleCodeEditor) -> Unit)? = null,
    val insertItems: (editor: ExtensibleCodeEditor) -> List<MenuItem> = { emptyList() },
    val extraMenuItems: (editor: ExtensibleCodeEditor, target: EditorMenuTarget) -> List<MenuItem> = { _, _ ->
        emptyList()
    },
)
