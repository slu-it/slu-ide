package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.markupediting.FormatToolbar
import dev.sluide.editors.markupediting.SectionEntry
import dev.sluide.editors.markupediting.SectionSpec
import dev.sluide.editors.markupediting.ToolbarSpec
import javafx.scene.control.Button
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
 * The toolbar item of the Markdown editing helpers (ADR 0206, 0207): a [FormatToolbar] of four subgroups, Bold, Italic,
 * Strikethrough, Code | the Heading dropdown | Bullet, Numbered and Task List, Quote | Link, Image, Table, or, when
 * the toolbar is too narrow, the Format dropdown with the same items. The Image and Table items show only while
 * [parts] has their hooks. FX thread.
 */
internal class MarkdownToolbar(
    editor: ExtensibleCodeEditor,
    actions: MarkdownActions,
    parts: MarkdownEditingParts,
    windows: Boolean,
) {
    private val inlineSpecs =
        listOf(
            ToolbarSpec("markdown-bold", MaterialDesignF.FORMAT_BOLD, "Bold", MarkdownKeys.BOLD) {
                actions.inline(InlineStyle.BOLD)
            },
            ToolbarSpec("markdown-italic", MaterialDesignF.FORMAT_ITALIC, "Italic", MarkdownKeys.ITALIC) {
                actions.inline(InlineStyle.ITALIC)
            },
            ToolbarSpec(
                "markdown-strikethrough",
                MaterialDesignF.FORMAT_STRIKETHROUGH,
                "Strikethrough",
                MarkdownKeys.STRIKETHROUGH,
            ) { actions.inline(InlineStyle.STRIKETHROUGH) },
            ToolbarSpec("markdown-code", MaterialDesignC.CODE_TAGS, "Inline Code", MarkdownKeys.CODE) {
                actions.inline(InlineStyle.CODE)
            },
        )

    private val listSpecs =
        listOf(
            ToolbarSpec("markdown-bullets", MaterialDesignF.FORMAT_LIST_BULLETED, "Bullet List", null) {
                actions.block(BlockStyle.BULLET)
            },
            ToolbarSpec("markdown-numbers", MaterialDesignF.FORMAT_LIST_NUMBERED, "Numbered List", null) {
                actions.block(BlockStyle.NUMBERED)
            },
            ToolbarSpec("markdown-tasks", MaterialDesignF.FORMAT_LIST_CHECKS, "Task List", null) {
                actions.block(BlockStyle.TASK)
            },
            ToolbarSpec("markdown-quote", MaterialDesignF.FORMAT_QUOTE_CLOSE, "Quote", null) {
                actions.block(BlockStyle.QUOTE)
            },
        )

    private val insertSpecs =
        listOf(
            ToolbarSpec("markdown-link", MaterialDesignL.LINK_VARIANT, "Link", MarkdownKeys.LINK) { actions.link() },
            ToolbarSpec("markdown-image", MaterialDesignI.IMAGE_OUTLINE, "Image", null, parts.insertImage != null) {
                parts.insertImage?.invoke(editor)
            },
            ToolbarSpec("markdown-table", MaterialDesignT.TABLE, "Table", null, parts.insertTable != null) { anchor ->
                parts.insertTable?.invoke(editor, anchor)
            },
        )

    private val toolbar =
        FormatToolbar(
            editor,
            windows,
            "markdown-edit-group",
            "markdown-format",
            MaterialDesignF.FORMAT_TEXT,
            SectionSpec(
                "markdown-heading",
                "Heading",
                MaterialDesignF.FORMAT_HEADER_POUND,
                HEADING_LEVELS.map { level ->
                    SectionEntry(headingLabel(level), MarkdownKeys.heading(level)) { actions.heading(level) }
                },
                MarkdownKeys.heading(1),
                "1…6, 0",
            ),
            inlineSpecs,
            listSpecs,
            insertSpecs,
        )

    /** The Table button, the anchor of the table popup when it is opened from here. */
    val tableButton: Button get() = toolbar.lastInsertButton

    /** The whole toolbar item: the four subgroups, or the Format dropdown while the toolbar is too narrow. */
    val group: ToolbarGroup get() = toolbar.group
}
