package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markupediting.EditingKeys
import dev.sluide.editors.markupediting.editingMenuItem
import dev.sluide.editors.markupediting.editingSubmenu
import javafx.scene.Node
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCodeCombination

/** The section levels of the menus: the document title, levels 1 to 5, then a paragraph (0). */
internal val SECTION_LEVELS = (1..5) + 0

/** The label of a section [level] in menus, level 0 being a paragraph. */
internal fun sectionLabel(level: Int) = if (level == 0) "Paragraph" else "Section Level $level"

/**
 * The context menu items of the AsciiDoc editing helpers (ADR 0212): the submenus Format and Insert. Built each time
 * the menu shows; while [editor] cannot be edited (read-only, or locked, e.g. by Read Aloud) the submenus are
 * disabled, with the reason in their label. The keys are shown only: the extension's key bindings take them, and where
 * [windows] leaves the Shortcut+Alt keys unbound ([EditingKeys.isBound]) they are not shown either. [tableAnchor]
 * anchors the table popup when the editor has no text area in a scene.
 */
internal class AsciidocMenus(
    private val editor: ExtensibleCodeEditor,
    private val actions: AsciidocActions,
    private val parts: AsciidocEditingParts,
    private val tableAnchor: Node,
    private val windows: Boolean,
) {
    fun items(): List<MenuItem> {
        val editable = editor.canApplyEdits
        return listOf(
            editingSubmenu("Format", editable, ::formatItems),
            editingSubmenu("Insert", editable, ::insertItems),
        )
    }

    private fun formatItems(): List<MenuItem> =
        listOf(
            item("Bold", AsciidocKeys.BOLD) { actions.inline(InlineStyle.BOLD) },
            item("Italic", AsciidocKeys.ITALIC) { actions.inline(InlineStyle.ITALIC) },
            item("Strikethrough", AsciidocKeys.STRIKETHROUGH) { actions.inline(InlineStyle.STRIKETHROUGH) },
            item("Monospace", AsciidocKeys.MONOSPACE) { actions.inline(InlineStyle.MONOSPACE) },
            Menu("Section").apply {
                items += item("Document Title") { actions.documentTitle() }
                items +=
                    SECTION_LEVELS.map { level ->
                        item(sectionLabel(level), AsciidocKeys.section(level)) { actions.sectionLevel(level) }
                    }
            },
            item("Bullet List") { actions.block(BlockStyle.BULLET) },
            item("Numbered List") { actions.block(BlockStyle.NUMBERED) },
            item("Checklist") { actions.block(BlockStyle.CHECKLIST) },
            item("Toggle Checklist", AsciidocKeys.TOGGLE_CHECKLIST) { actions.toggleChecklist() },
            item("Quote") { actions.quote() },
            item("Link", AsciidocKeys.LINK) { actions.link() },
            item("Code Block") { actions.codeBlock() },
            item("Horizontal Rule") { actions.rule() },
        )

    private fun insertItems(): List<MenuItem> =
        listOfNotNull(
            Menu("Admonition").apply {
                items += Admonition.entries.map { kind -> item(kind.label) { actions.admonition(kind) } }
            },
            item("Source Block…") { actions.sourceBlock() },
            item("Sidebar") { actions.sidebar() },
            item("Example") { actions.example() },
            parts.insertImage?.let { hook -> item("Image…") { hook(editor) } },
            parts.insertTable?.let { hook -> item("Table…") { hook(editor, editor.popupOwner ?: tableAnchor) } },
        ) + parts.insertItems(editor)

    private fun item(
        label: String,
        key: KeyCodeCombination? = null,
        action: () -> Unit,
    ) = editingMenuItem(label, key, windows, action)
}
