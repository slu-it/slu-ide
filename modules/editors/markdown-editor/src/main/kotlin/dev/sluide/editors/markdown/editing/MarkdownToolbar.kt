package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.toolbarSubgroup
import dev.sluide.editors.markupediting.EditingKeys
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.CustomMenuItem
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.control.MenuButton
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.Tooltip
import javafx.scene.input.KeyCodeCombination
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignC
import org.kordamp.ikonli.materialdesign2.MaterialDesignF
import org.kordamp.ikonli.materialdesign2.MaterialDesignI
import org.kordamp.ikonli.materialdesign2.MaterialDesignL
import org.kordamp.ikonli.materialdesign2.MaterialDesignT

/** The heading levels in menus: 1 to 6, then a paragraph. */
private val HEADING_LEVELS = (1..6) + 0

/** The labels of the heading levels in menus, level 0 being a paragraph. */
internal fun headingLabel(level: Int) = if (level == 0) "Paragraph" else "Heading $level"

/**
 * The toolbar item of the Markdown editing helpers (ADR 0206, 0207): one [group] of four subgroups, Bold, Italic,
 * Strikethrough, Code | the Heading dropdown | Bullet, Numbered and Task List, Quote | Link, Image, Table, or, when
 * the toolbar is too narrow, the [formatButton], a "Format" dropdown (icon and text) with the same items. Buttons and
 * dropdown never take the focus, so that a click leaves it in the text, and are disabled while [editor] cannot be
 * edited. The Image and Table items show only while [parts] has their hooks. FX thread.
 */
internal class MarkdownToolbar(
    private val editor: ExtensibleCodeEditor,
    private val actions: MarkdownActions,
    parts: MarkdownEditingParts,
    private val windows: Boolean,
) {
    /** One action of the toolbar: a button of the full form and an item of the Format menu, both made from this. */
    private class Spec(
        val id: String,
        val icon: Ikon,
        val label: String,
        val key: KeyCodeCombination?,
        /** Whether the button and the item show: false while a hook they need is missing. */
        val shown: Boolean = true,
        /** Runs the action; the node it was started from anchors a popup. */
        val run: (anchor: Node) -> Unit,
    )

    private val inlineSpecs =
        listOf(
            Spec("markdown-bold", MaterialDesignF.FORMAT_BOLD, "Bold", MarkdownKeys.BOLD) {
                actions.inline(InlineStyle.BOLD)
            },
            Spec("markdown-italic", MaterialDesignF.FORMAT_ITALIC, "Italic", MarkdownKeys.ITALIC) {
                actions.inline(InlineStyle.ITALIC)
            },
            Spec(
                "markdown-strikethrough",
                MaterialDesignF.FORMAT_STRIKETHROUGH,
                "Strikethrough",
                MarkdownKeys.STRIKETHROUGH,
            ) { actions.inline(InlineStyle.STRIKETHROUGH) },
            Spec("markdown-code", MaterialDesignC.CODE_TAGS, "Inline Code", MarkdownKeys.CODE) {
                actions.inline(InlineStyle.CODE)
            },
        )

    private val listSpecs =
        listOf(
            Spec("markdown-bullets", MaterialDesignF.FORMAT_LIST_BULLETED, "Bullet List", null) {
                actions.block(BlockStyle.BULLET)
            },
            Spec("markdown-numbers", MaterialDesignF.FORMAT_LIST_NUMBERED, "Numbered List", null) {
                actions.block(BlockStyle.NUMBERED)
            },
            Spec("markdown-tasks", MaterialDesignF.FORMAT_LIST_CHECKS, "Task List", null) {
                actions.block(BlockStyle.TASK)
            },
            Spec("markdown-quote", MaterialDesignF.FORMAT_QUOTE_CLOSE, "Quote", null) {
                actions.block(BlockStyle.QUOTE)
            },
        )

    private val insertSpecs =
        listOf(
            Spec("markdown-link", MaterialDesignL.LINK_VARIANT, "Link", MarkdownKeys.LINK) { actions.link() },
            Spec("markdown-image", MaterialDesignI.IMAGE_OUTLINE, "Image", null, parts.insertImage != null) {
                parts.insertImage?.invoke(editor)
            },
            Spec("markdown-table", MaterialDesignT.TABLE, "Table", null, parts.insertTable != null) { anchor ->
                parts.insertTable?.invoke(editor, anchor)
            },
        )

    /** The rows of the Format menu, which all take the width of the widest. */
    private val rows = mutableListOf<FormatRow>()

    /** The compact form of the group: one Format dropdown, the anchor of the table popup when opened from there. */
    val formatButton: MenuButton =
        MenuButton("Format", FontIcon(MaterialDesignF.FORMAT_TEXT)).apply {
            id = "markdown-format"
            isFocusTraversable = false
            disableProperty().bind(editor.editableProperty.map { !it })
            items +=
                inlineSpecs.map(::item) + SeparatorMenuItem() + headingSubmenu() + SeparatorMenuItem() +
                listSpecs.map(::item) + SeparatorMenuItem() + insertSpecs.map(::item)
        }

    private fun headingSubmenu() =
        Menu("Heading").apply {
            val headingRows = mutableListOf<FormatRow>()
            items +=
                HEADING_LEVELS.map { level ->
                    item(headingLabel(level), MarkdownKeys.heading(level), true, headingRows) { actions.heading(level) }
                }
        }

    private fun item(spec: Spec): MenuItem = item(spec.label, spec.key, spec.shown, rows) { spec.run(formatButton) }

    /**
     * A Format item with its key shown at the right edge as a label, not as an accelerator: a menu button's items
     * would put their accelerators on the scene, where the key would also work with the focus outside the text.
     * The editor's own key bindings take the keys.
     */
    private fun item(
        label: String,
        key: KeyCodeCombination?,
        shown: Boolean,
        rows: MutableList<FormatRow>,
        action: () -> Unit,
    ): MenuItem {
        val keyText = key?.let { EditingKeys.shownKey(it, windows) }?.displayText
        val content =
            FormatRow(rows, Label(label), Label(keyText).apply { styleClass += "format-key" }).also { rows += it }
        return CustomMenuItem(content).apply {
            text = label
            isVisible = shown
            setOnAction { action() }
        }
    }

    private val insertButtons = insertSpecs.map(::button)

    /** The Table button, the anchor of the table popup when it is opened from here. */
    val tableButton: Button = insertButtons.last()

    /** The whole toolbar item: the four subgroups, or the Format dropdown while the toolbar is too narrow. */
    val group: ToolbarGroup =
        ToolbarGroup(
            listOf(
                toolbarSubgroup(*inlineSpecs.map(::button).toTypedArray()),
                toolbarSubgroup(headingMenu()),
                toolbarSubgroup(*listSpecs.map(::button).toTypedArray()),
                toolbarSubgroup(*insertButtons.toTypedArray()),
            ),
            listOf(formatButton),
            ToolbarGroup.Rank.EDITING,
        ).apply {
            styleClass += "markdown-edit-group"
            // Items for editing the text go with the text: not in the preview-only mode of a preview view.
            visibleProperty().bind(editor.textShownProperty)
            managedProperty().bind(visibleProperty())
        }

    private fun headingMenu() =
        MenuButton(null, FontIcon(MaterialDesignF.FORMAT_HEADER_POUND)).apply {
            id = "markdown-heading"
            accessibleText = "Heading"
            isFocusTraversable = false
            val key = EditingKeys.shownKey(MarkdownKeys.heading(1), windows)
            tooltip = Tooltip(if (key == null) "Heading" else "Heading (${key.displayText.dropLast(1)}1…6, 0)")
            items +=
                HEADING_LEVELS.map { level ->
                    MenuItem(headingLabel(level)).apply { setOnAction { actions.heading(level) } }
                }
            disableProperty().bind(editor.editableProperty.map { !it })
        }

    private fun button(spec: Spec): Button =
        Button(null, FontIcon(spec.icon)).apply {
            id = spec.id
            accessibleText = spec.label
            isFocusTraversable = false
            val key = spec.key?.let { EditingKeys.shownKey(it, windows) }
            tooltip = Tooltip(if (key == null) spec.label else "${spec.label} (${key.displayText})")
            disableProperty().bind(editor.editableProperty.map { !it })
            setOnAction { spec.run(this) }
            isVisible = spec.shown
            isManaged = spec.shown
        }
}

/**
 * The content of a Format item: its label, then its key at the right edge (the "format-key" label is also what tests
 * read the key from). A menu sizes a custom item's content to its own preferred width, so every row of one menu
 * ([rows]) answers with the widest one's: the keys line up and a click anywhere along the row reaches it. A row that
 * was never shown has no styles or size yet, so it never is the widest.
 */
internal class FormatRow(
    private val rows: List<FormatRow>,
    label: Label,
    key: Label,
) : HBox(16.0, label, Region().apply { setHgrow(this, Priority.ALWAYS) }, key) {
    override fun computePrefWidth(height: Double): Double = rows.maxOf { it.ownPrefWidth(height) }

    private fun ownPrefWidth(height: Double) = super.computePrefWidth(height)
}
