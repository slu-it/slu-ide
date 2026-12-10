package dev.sluide.editors.asciidoc.editing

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

/**
 * The toolbar item of the AsciiDoc editing helpers (ADR 0212, 0207): a [FormatToolbar] of four subgroups, Bold, Italic,
 * Strikethrough, Monospace | the Section dropdown | Bullet, Numbered List, Checklist, Quote | Link, Image, Table, or,
 * when the toolbar is too narrow, the Format dropdown with the same items. The Image and Table items show only while
 * [parts] has their hooks. FX thread.
 */
internal class AsciidocToolbar(
    editor: ExtensibleCodeEditor,
    actions: AsciidocActions,
    parts: AsciidocEditingParts,
    windows: Boolean,
) {
    private val inlineSpecs =
        listOf(
            ToolbarSpec("asciidoc-bold", MaterialDesignF.FORMAT_BOLD, "Bold", AsciidocKeys.BOLD) {
                actions.inline(InlineStyle.BOLD)
            },
            ToolbarSpec("asciidoc-italic", MaterialDesignF.FORMAT_ITALIC, "Italic", AsciidocKeys.ITALIC) {
                actions.inline(InlineStyle.ITALIC)
            },
            ToolbarSpec(
                "asciidoc-strikethrough",
                MaterialDesignF.FORMAT_STRIKETHROUGH,
                "Strikethrough",
                AsciidocKeys.STRIKETHROUGH,
            ) { actions.inline(InlineStyle.STRIKETHROUGH) },
            ToolbarSpec("asciidoc-monospace", MaterialDesignC.CODE_TAGS, "Monospace", AsciidocKeys.MONOSPACE) {
                actions.inline(InlineStyle.MONOSPACE)
            },
        )

    private val listSpecs =
        listOf(
            ToolbarSpec("asciidoc-bullets", MaterialDesignF.FORMAT_LIST_BULLETED, "Bullet List", null) {
                actions.block(BlockStyle.BULLET)
            },
            ToolbarSpec("asciidoc-numbers", MaterialDesignF.FORMAT_LIST_NUMBERED, "Numbered List", null) {
                actions.block(BlockStyle.NUMBERED)
            },
            ToolbarSpec("asciidoc-checklist", MaterialDesignF.FORMAT_LIST_CHECKS, "Checklist", null) {
                actions.block(BlockStyle.CHECKLIST)
            },
            ToolbarSpec("asciidoc-quote", MaterialDesignF.FORMAT_QUOTE_CLOSE, "Quote", null) { actions.quote() },
        )

    private val insertSpecs =
        listOf(
            ToolbarSpec("asciidoc-link", MaterialDesignL.LINK_VARIANT, "Link", AsciidocKeys.LINK) { actions.link() },
            ToolbarSpec("asciidoc-image", MaterialDesignI.IMAGE_OUTLINE, "Image", null, parts.insertImage != null) {
                parts.insertImage?.invoke(editor)
            },
            ToolbarSpec("asciidoc-table", MaterialDesignT.TABLE, "Table", null, parts.insertTable != null) { anchor ->
                parts.insertTable?.invoke(editor, anchor)
            },
        )

    private val sectionEntries =
        listOf(SectionEntry("Document Title", null) { actions.documentTitle() }) +
            SECTION_LEVELS.map { level ->
                SectionEntry(sectionLabel(level), AsciidocKeys.section(level)) { actions.sectionLevel(level) }
            }

    private val toolbar =
        FormatToolbar(
            editor,
            windows,
            "asciidoc-edit-group",
            "asciidoc-format",
            MaterialDesignF.FORMAT_TEXT,
            SectionSpec(
                "asciidoc-section",
                "Section",
                MaterialDesignF.FORMAT_HEADER_POUND,
                sectionEntries,
                AsciidocKeys.section(1),
                "1…5, 0",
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
