package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.MenuButton
import javafx.scene.control.MenuItem
import javafx.scene.control.Tooltip
import javafx.scene.input.KeyCombination
import javafx.scene.layout.HBox
import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignC
import org.kordamp.ikonli.materialdesign2.MaterialDesignF
import org.kordamp.ikonli.materialdesign2.MaterialDesignI
import org.kordamp.ikonli.materialdesign2.MaterialDesignL
import org.kordamp.ikonli.materialdesign2.MaterialDesignT

private val STYLESHEET =
    checkNotNull(MarkdownToolbar::class.java.getResource("/dev/sluide/editors/markdown/markdown-editing.css"))
        .toExternalForm()

/** The labels of the heading levels in menus, level 0 being a paragraph. */
internal fun headingLabel(level: Int) = if (level == 0) "Paragraph" else "Heading $level"

/**
 * The toolbar items of the Markdown editing helpers (ADR 0206), in [groups] that wrap as units: Bold, Italic,
 * Strikethrough, Code | the Heading dropdown | Bullet, Numbered and Task List, Quote | Link, Image, Table. Icon-only
 * buttons that never take the focus, so that a click leaves it in the text, disabled while [editor] cannot be edited.
 * The Image and Table buttons show only while [parts] has their hooks. FX thread.
 */
internal class MarkdownToolbar(
    private val editor: ExtensibleCodeEditor,
    private val actions: MarkdownActions,
    parts: MarkdownEditingParts,
    private val windows: Boolean,
) {
    /** The Table button, the anchor of the table popup when it is opened from here. */
    val tableButton: Button =
        button("markdown-table", MaterialDesignT.TABLE, "Table", null) {
            parts.insertTable?.invoke(editor, tableButton)
        }.apply { showOnlyIf(parts.insertTable != null) }

    private val imageButton =
        button("markdown-image", MaterialDesignI.IMAGE_OUTLINE, "Image", null) {
            parts.insertImage?.invoke(editor)
        }.apply { showOnlyIf(parts.insertImage != null) }

    val groups: List<Node> =
        listOf(
            group(
                button("markdown-bold", MaterialDesignF.FORMAT_BOLD, "Bold", MarkdownKeys.BOLD) {
                    actions.inline(InlineStyle.BOLD)
                },
                button("markdown-italic", MaterialDesignF.FORMAT_ITALIC, "Italic", MarkdownKeys.ITALIC) {
                    actions.inline(InlineStyle.ITALIC)
                },
                button(
                    "markdown-strikethrough",
                    MaterialDesignF.FORMAT_STRIKETHROUGH,
                    "Strikethrough",
                    MarkdownKeys.STRIKETHROUGH,
                ) { actions.inline(InlineStyle.STRIKETHROUGH) },
                button("markdown-code", MaterialDesignC.CODE_TAGS, "Inline Code", MarkdownKeys.CODE) {
                    actions.inline(InlineStyle.CODE)
                },
            ),
            group(headingMenu()),
            group(
                button("markdown-bullets", MaterialDesignF.FORMAT_LIST_BULLETED, "Bullet List", null) {
                    actions.block(BlockStyle.BULLET)
                },
                button("markdown-numbers", MaterialDesignF.FORMAT_LIST_NUMBERED, "Numbered List", null) {
                    actions.block(BlockStyle.NUMBERED)
                },
                button("markdown-tasks", MaterialDesignF.FORMAT_LIST_CHECKS, "Task List", null) {
                    actions.block(BlockStyle.TASK)
                },
                button("markdown-quote", MaterialDesignF.FORMAT_QUOTE_CLOSE, "Quote", null) {
                    actions.block(BlockStyle.QUOTE)
                },
            ),
            group(
                button("markdown-link", MaterialDesignL.LINK_VARIANT, "Link", shownKey(MarkdownKeys.LINK, windows)) {
                    actions.link()
                },
                imageButton,
                tableButton,
            ),
        )

    private fun headingMenu() =
        MenuButton(null, FontIcon(MaterialDesignF.FORMAT_HEADER_POUND)).apply {
            id = "markdown-heading"
            styleClass += "markdown-edit-choice"
            isFocusTraversable = false
            val key = shownKey(MarkdownKeys.heading(1), windows)
            tooltip = Tooltip(if (key == null) "Heading" else "Heading (${key.displayText.dropLast(1)}1…6, 0)")
            items += (1..6).map { headingItem(it) } + headingItem(0)
            disableProperty().bind(editor.editableProperty.map { !it })
        }

    private fun headingItem(level: Int) = MenuItem(headingLabel(level)).apply { setOnAction { actions.heading(level) } }

    private fun button(
        id: String,
        icon: Ikon,
        label: String,
        key: KeyCombination?,
        action: () -> Unit,
    ): Button =
        Button(null, FontIcon(icon)).apply {
            this.id = id
            styleClass += "markdown-edit-button"
            isFocusTraversable = false
            tooltip = Tooltip(if (key == null) label else "$label (${key.displayText})")
            disableProperty().bind(editor.editableProperty.map { !it })
            setOnAction { action() }
        }

    private fun Node.showOnlyIf(shown: Boolean) {
        isVisible = shown
        isManaged = shown
    }

    private fun group(vararg nodes: Node): HBox =
        HBox(*nodes).apply {
            styleClass += "markdown-edit-group"
            alignment = Pos.CENTER_LEFT
            // It carries its look into the toolbars of other modules.
            stylesheets += STYLESHEET
            HBox.setMargin(this, Insets(0.0, 6.0, 0.0, 0.0))
            // Items for editing the text go with the text: not in the preview-only mode of a preview view.
            visibleProperty().bind(editor.textShownProperty)
            managedProperty().bind(visibleProperty())
        }
}
