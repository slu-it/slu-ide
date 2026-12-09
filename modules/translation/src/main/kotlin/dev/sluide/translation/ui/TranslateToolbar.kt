package dev.sluide.translation.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.cutAtWidth
import dev.sluide.editors.core.fixedWidth
import dev.sluide.translation.engine.Language
import dev.sluide.translation.engine.Quality
import dev.sluide.translation.session.SourceChoice
import dev.sluide.translation.session.TranslateModel
import dev.sluide.translation.session.TranslateStatus
import dev.sluide.translation.text.Markup
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.MenuButton
import javafx.scene.control.RadioMenuItem
import javafx.scene.control.ToggleGroup
import javafx.scene.control.Tooltip
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignC
import org.kordamp.ikonli.materialdesign2.MaterialDesignF

/** What the source picker shows: `Detect`, `Detect (German)` once detected, or the picked language. */
internal fun sourceLabel(
    source: SourceChoice,
    detected: Language?,
): String =
    when (source) {
        SourceChoice.Detect -> detected?.let { "Detect (${it.name})" } ?: "Detect"
        is SourceChoice.Picked -> source.language.name
    }

/** What the markup menu names a [markup]. */
internal fun markupName(markup: Markup): String =
    when (markup) {
        Markup.PLAIN -> "Plain text"
        Markup.MARKDOWN -> "Markdown"
        Markup.ASCIIDOC -> "AsciiDoc"
    }

/** What the markup menu button reads for the chosen [markup]. */
internal fun markupLabel(markup: Markup): String = "Markup: ${markupName(markup)}"

/** The scratch file's extension for the translation: the one of its [markup] (`md`, `adoc` or `txt`). */
internal fun scratchExtension(markup: Markup): String = markup.extension

/**
 * The toolbar of the Translate tab as groups (ADR 0207): the source and target pickers, quality with the markup menu,
 * the status text, and at the right Copy and Open as Scratch. It forwards the user's choices to [model] and shows what [show] is given.
 */
internal class TranslateToolbar(
    private val model: TranslateModel,
    private val openScratch: (text: String, extension: String) -> Unit,
) {
    private val source =
        ChoicePicker<SourceChoice>(
            "translate-source",
            "Source language",
            listOf(Choice<SourceChoice>(SourceChoice.Detect, "Detect")) +
                model.sources.map { Choice(SourceChoice.Picked(it), it.name) },
        ) { model.chooseSource(it) }
    private val target =
        ChoicePicker<Language>(
            "translate-target",
            "Target language",
            model.targets.map { Choice(it, it.name) },
        ) { model.chooseTarget(it) }
    private val quality =
        ComboBox<Quality>().apply {
            id = "translate-quality"
            isFocusTraversable = false
            tooltip = Tooltip("Quality: Medium is smaller and faster, High is more exact")
            items.setAll(Quality.entries)
            setCellFactory { QualityCell() }
            buttonCell = QualityCell()
            valueProperty().subscribe { _, chosen -> if (!updating && chosen != null) model.chooseQuality(chosen) }
        }
    private val markupItems = LinkedHashMap<Markup, RadioMenuItem>()
    private val markup =
        MenuButton().apply {
            id = "translate-markup"
            isFocusTraversable = false
            tooltip = Tooltip("Keep the markup of Markdown or AsciiDoc, translate only the text")
            val group = ToggleGroup()
            for (choice in Markup.entries) {
                val item =
                    RadioMenuItem(markupName(choice)).apply {
                        toggleGroup = group
                        setOnAction { model.chooseMarkup(choice) }
                    }
                markupItems[choice] = item
                items += item
            }
            fixedWidth(markupLabel(Markup.PLAIN), markupLabel(Markup.MARKDOWN), markupLabel(Markup.ASCIIDOC))
        }
    private val status =
        Label().apply {
            id = "translate-status"
            styleClass += "translate-status"

            // A group's width must not depend on changing text (ADR 0207): the width of the widest regular status,
            // the fixed texts and the longest counter; a longer text (a failure's message, "Already <language>",
            // `noRoute`'s "No translation from ... to ...") is cut with an ellipsis and shown in the tooltip.
            cutAtWidth(
                TranslateStatus.CHOOSE_TARGET,
                TranslateStatus.NOT_DETECTED,
                TranslateStatus.TOO_LARGE,
                TranslateStatus.translating(999, 999),
            )
        }
    private val copy =
        Button(null, FontIcon(MaterialDesignC.CONTENT_COPY)).apply {
            id = "translate-copy"
            styleClass += "translate-button"
            isFocusTraversable = false
            tooltip = Tooltip("Copy the translation")
            setOnAction {
                Clipboard.getSystemClipboard().setContent(
                    ClipboardContent().apply { putString(model.output) },
                )
            }
        }
    private val scratch =
        Button(null, FontIcon(MaterialDesignF.FILE_PLUS_OUTLINE)).apply {
            id = "translate-scratch"
            styleClass += "translate-button"
            isFocusTraversable = false
            tooltip = Tooltip("Open the translation as a scratch file")
            setOnAction { openScratch(model.output, scratchExtension(model.markup)) }
        }
    private var updating = false

    val node: WrappingToolbar =
        WrappingToolbar().apply {
            leading.setAll(
                ToolbarGroup(listOf(source.node, target.node)),
                ToolbarGroup(listOf(quality, markup)),
                ToolbarGroup(listOf(status)),
            )
            trailing.setAll(ToolbarGroup(listOf(copy, scratch)))
            styleClass += "translate-toolbar"
        }

    /** Shows [model]'s state, with [statusText] as the status. */
    fun show(statusText: String) {
        source.show(sourceLabel(model.source, model.detected), model.source)
        target.show(model.target?.name ?: "Choose target…", model.target)
        updating = true
        try {
            quality.value = model.quality
        } finally {
            updating = false
        }
        markup.text = markupLabel(model.markup)
        markupItems[model.markup]?.isSelected = true
        status.text = statusText
        copy.isDisable = model.output.isEmpty()
        scratch.isDisable = model.output.isEmpty()
    }

    private class QualityCell : javafx.scene.control.ListCell<Quality>() {
        override fun updateItem(
            item: Quality?,
            empty: Boolean,
        ) {
            super.updateItem(item, empty)
            text = if (empty || item == null) null else qualityName(item)
        }
    }
}
