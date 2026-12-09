package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markupediting.EditingKeys
import javafx.scene.Node
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCodeCombination

/**
 * The context menu items of the Markdown editing helpers (ADR 0206): the submenus Format and, while there are items for
 * it, Insert. Built each time the menu shows; while [editor] cannot be edited (read-only, or locked, e.g. by Read
 * Aloud) the submenus are disabled, with the reason in their label. The keys are shown only: the extension's key
 * bindings take them, and where [windows] leaves the Shortcut+Alt keys unbound ([EditingKeys.isBound]) they are not
 * shown either.
 * [tableAnchor] anchors the table popup when the editor has no text area in a scene.
 */
internal class MarkdownMenus(
    private val editor: ExtensibleCodeEditor,
    private val actions: MarkdownActions,
    private val parts: MarkdownEditingParts,
    private val tableAnchor: Node,
    private val windows: Boolean,
) {
    fun items(): List<MenuItem> {
        val editable = editor.canApplyEdits
        val insert = insertItems()
        return listOfNotNull(
            submenu("Format", editable, ::formatItems),
            if (insert.isEmpty()) null else submenu("Insert", editable) { insert },
        )
    }

    private fun submenu(
        label: String,
        editable: Boolean,
        items: () -> List<MenuItem>,
    ): Menu =
        if (editable) {
            Menu(label).apply { this.items += items() }
        } else {
            Menu("$label (not editable)").apply { isDisable = true }
        }

    private fun formatItems(): List<MenuItem> =
        listOf(
            item("Bold", MarkdownKeys.BOLD) { actions.inline(InlineStyle.BOLD) },
            item("Italic", MarkdownKeys.ITALIC) { actions.inline(InlineStyle.ITALIC) },
            item("Strikethrough", MarkdownKeys.STRIKETHROUGH) { actions.inline(InlineStyle.STRIKETHROUGH) },
            item("Inline Code", MarkdownKeys.CODE) { actions.inline(InlineStyle.CODE) },
            item("Link", MarkdownKeys.LINK) { actions.link() },
            Menu("Heading").apply {
                items += (1..6).map { heading(it) } + heading(0)
            },
            item("Bullet List") { actions.block(BlockStyle.BULLET) },
            item("Numbered List") { actions.block(BlockStyle.NUMBERED) },
            item("Task List") { actions.block(BlockStyle.TASK) },
            item("Toggle Task", MarkdownKeys.TOGGLE_TASK) { actions.toggleTask() },
            item("Quote") { actions.block(BlockStyle.QUOTE) },
            item("Code Block") { actions.codeBlock() },
            item("Horizontal Rule") { actions.rule() },
        )

    private fun insertItems(): List<MenuItem> =
        listOfNotNull(
            parts.insertImage?.let { hook -> item("Image…") { hook(editor) } },
            parts.insertTable?.let { hook -> item("Table…") { hook(editor, editor.popupOwner ?: tableAnchor) } },
        ) + parts.insertItems(editor)

    private fun heading(level: Int) = item(headingLabel(level), MarkdownKeys.heading(level)) { actions.heading(level) }

    private fun item(
        label: String,
        key: KeyCodeCombination? = null,
        action: () -> Unit,
    ) = MenuItem(label).apply {
        accelerator = key?.let { EditingKeys.shownKey(it, windows) }
        setOnAction { action() }
    }
}
