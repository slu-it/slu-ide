package dev.sluide.editors.preview

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.modeGroup
import javafx.beans.property.BooleanProperty
import javafx.beans.property.ObjectProperty
import javafx.beans.value.ObservableValue
import javafx.collections.FXCollections
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.MenuButton
import javafx.scene.control.RadioMenuItem
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.control.Tooltip
import javafx.scene.web.WebView
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignF

private const val LIVE_TOOLTIP = "Live Preview"
private const val LIVE_BLOCKED = "preview-live-blocked"

/**
 * The toolbar of a [PreviewFileView] as feature groups (ADR 0207). On the left, the first group: Soft Wrap, what the
 * [preview] has (the scripts toggle, the table of contents' button, the zoom controls of an image or diagram that
 * [zooms][Preview.zooms], the fold controls and the Copy Formatted button), its own [toggles][Preview.toggles]
 * ([toggleButtons]), the Live Preview toggle (icon-only, for a preview that follows the editor's text while its side
 * shows, ADR 0209) and Export, which shows in every mode (it exports the shown text offscreen, ADR 0058). Then the
 * groups the source's editor extensions added ([contributed], in every mode), as they are. On the right, the
 * preview's own [choices][Preview.choices] ([choiceButtons], dropdowns) and [actions][Preview.actions]
 * ([actionButtons]) as one group, for every other preview the [zoom] controls as a group of their own (a document's,
 * ADR 0083) with a menu as compact form, and last the mode buttons ([buttons], one per [PreviewMode], in [modes]) as a
 * group with a dropdown as compact form. Choices, actions and the zoom show only while the preview shows, so not in
 * Source; a group without shown nodes takes no room. A document's zoom is disabled while a figure is maximized
 * ([figureOpen]), as it would zoom the page under it. Everything runs on the FX thread.
 */
internal class PreviewToolbar(
    preview: Preview,
    modes: ToggleGroup,
    mode: ObjectProperty<PreviewMode>,
    scripts: BooleanProperty,
    toc: TableOfContents?,
    export: ExportControls?,
    zoom: ZoomControls,
    folds: FoldControls?,
    copy: CopyFormattedControls?,
    webView: WebView,
    softWrap: Node,
    live: LiveUpdates,
    contributed: ObservableList<Node> = FXCollections.emptyObservableList(),
    figureOpen: ObservableValue<Boolean>,
) {
    val buttons =
        PreviewMode.entries.map { mode ->
            ToggleButton(mode.label).apply {
                toggleGroup = modes
                userData = mode
                styleClass += "preview-mode"
                // A click leaves the focus where it is, e.g. in the preview, whose zoom keys keep working.
                isFocusTraversable = false
            }
        }

    /** The dropdowns of the preview's own ([Preview.choices]), before the action buttons. */
    val choiceButtons: List<MenuButton> =
        preview.choices.map { choice ->
            choiceButton(choice).apply {
                visibleProperty().bind(mode.map { it != PreviewMode.SOURCE })
                managedProperty().bind(visibleProperty())
            }
        }

    val actionButtons =
        preview.actions.map { action ->
            Button(action.label).apply {
                styleClass += "preview-action"
                tooltip = Tooltip(action.tooltip)
                isFocusTraversable = false
                disableProperty().bind(action.disabled)
                visibleProperty().bind(mode.map { it != PreviewMode.SOURCE })
                managedProperty().bind(visibleProperty())
                setOnAction { action.run() }
            }
        }

    /** The toggles of the preview's own ([Preview.toggles]), after its other left controls. */
    val toggleButtons: List<ToggleButton> =
        preview.toggles.map { toggle ->
            ToggleButton(toggle.label).apply {
                styleClass += "preview-toggle"
                tooltip = Tooltip(toggle.tooltip)
                // A click leaves the focus where it is.
                isFocusTraversable = false
                selectedProperty().bindBidirectional(toggle.selected)
                visibleProperty().bind(mode.map { it != PreviewMode.SOURCE })
                managedProperty().bind(visibleProperty())
            }
        }

    val node: WrappingToolbar

    init {
        softWrap.visibleProperty().bind(mode.map { it != PreviewMode.PREVIEW })
        softWrap.managedProperty().bind(softWrap.visibleProperty())
        val ownControls: List<Node> =
            if (preview.offersScripts) {
                listOf(
                    ToggleButton("Scripts").apply {
                        styleClass += "preview-scripts"
                        tooltip = Tooltip("Run the page's scripts. They can read the files served with the page.")
                        selectedProperty().bindBidirectional(scripts)
                    },
                )
            } else if (toc != null) {
                listOf(toc.button)
            } else if (preview.zooms) {
                listOf(zoom.node)
            } else if (folds != null) {
                folds.node.visibleProperty().bind(mode.map { it != PreviewMode.SOURCE })
                folds.node.managedProperty().bind(folds.node.visibleProperty())
                copy?.node?.let { copyNode ->
                    copyNode.visibleProperty().bind(mode.map { it != PreviewMode.SOURCE })
                    copyNode.managedProperty().bind(copyNode.visibleProperty())
                }
                listOfNotNull(folds.node, copy?.node)
            } else {
                emptyList()
            }
        // The preview's toggles come after its own controls, then the Live Preview toggle, then Export.
        val first =
            ToolbarGroup(
                listOf(softWrap) + ownControls + toggleButtons +
                    listOfNotNull(liveToggle(preview, live, mode), export?.button),
            )
        zoom.node.visibleProperty().bind(mode.map { it != PreviewMode.SOURCE })
        zoom.node.managedProperty().bind(zoom.node.visibleProperty())
        zoom.install(webView)
        // A document's zoom sits on the right: the left holds the preview's own buttons.
        val documentZoom =
            if (preview.zooms) {
                emptyList()
            } else {
                listOf(
                    ToolbarGroup(listOf(zoom.node), listOf(zoom.compactNode), ToolbarGroup.Rank.ZOOM).apply {
                        disableProperty().bind(figureOpen)
                    },
                )
            }
        val own = choiceButtons + actionButtons
        // Without choices and actions the group has no node and takes no room.
        val right = listOf(ToolbarGroup(own)) + documentZoom + modeGroup(buttons)
        node =
            WrappingToolbar().apply {
                styleClass += "preview-toolbar"

                // The contributed groups follow the first group as they are, as long as the source has them.
                fun showLeading() {
                    leading.setAll(listOf<Node>(first) + contributed)
                }
                showLeading()
                contributed.addListener(ListChangeListener { showLeading() })
                trailing.setAll(right)
            }
    }

    /** The Live Preview toggle (ADR 0209): icon-only, for a preview that follows the text, while its side shows. */
    private fun liveToggle(
        preview: Preview,
        live: LiveUpdates,
        mode: ObjectProperty<PreviewMode>,
    ): ToggleButton? {
        if (preview.liveUpdate == null) return null
        return ToggleButton(null, FontIcon(MaterialDesignF.FLASH)).apply {
            styleClass += "preview-live-toggle"
            // A click leaves the focus where it is.
            isFocusTraversable = false
            tooltip = Tooltip(LIVE_TOOLTIP)
            selectedProperty().bindBidirectional(live.enabled)
            // Dimmed, but clickable, while the file is too large to follow: the tooltip says why.
            live.blocked.subscribe { blocked ->
                styleClass.remove(LIVE_BLOCKED)
                if (blocked) styleClass += LIVE_BLOCKED
                tooltip.text = if (blocked) "$LIVE_TOOLTIP: too large for this file" else LIVE_TOOLTIP
            }
            visibleProperty().bind(mode.map { it != PreviewMode.SOURCE })
            managedProperty().bind(visibleProperty())
        }
    }

    private fun <T> choiceButton(choice: PreviewChoice<T>): MenuButton {
        val group = ToggleGroup()
        return MenuButton().apply {
            styleClass += "preview-choice"
            tooltip = Tooltip(choice.tooltip)
            // A choice leaves the focus where it is.
            isFocusTraversable = false
            textProperty().bind(choice.selected.map { "${choice.name}: ${choice.label(it)}" })
            for (option in choice.options) {
                val item =
                    RadioMenuItem(choice.label(option)).apply {
                        toggleGroup = group
                        setOnAction { choice.selected.value = option }
                    }
                choice.selected.subscribe { selected -> item.isSelected = selected == option }
                items += item
            }
        }
    }
}
