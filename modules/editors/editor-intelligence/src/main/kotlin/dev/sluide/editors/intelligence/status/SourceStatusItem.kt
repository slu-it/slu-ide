package dev.sluide.editors.intelligence.status

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceBanner
import dev.sluide.editors.intelligence.SourceStatus
import dev.sluide.editors.intelligence.StatusAction
import javafx.geometry.Pos
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.MenuItem
import javafx.scene.control.Tooltip
import javafx.scene.input.MouseButton
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region

/** The stylesheet of the status item. */
private val SOURCE_STATUS_CSS: String =
    checkNotNull(SourceStatusItem::class.java.getResource("source-status.css")).toExternalForm()

/**
 * The status of a [dev.sluide.editors.intelligence.StatusSource] (ADR 0145 amendment): its label at the right end of the
 * editor's status bar, in the row of the key path crumbs (the item grows over the rest of the bar and puts the label at
 * its right end), with the tooltip; a left-click on the label opens a `ContextMenu` of the actions, which run with the
 * editor. The banner, if any, is one editor banner with a button per action; the same message and action labels keep
 * the shown banner (its buttons run the newest actions), so a click or the hover is not lost to a rebuild. A `null`
 * status takes the item out of the bar and the banner away. Nothing takes the focus. FX thread.
 */
internal class SourceStatusItem(
    private val editor: ExtensibleCodeEditor,
) : StatusView {
    private val label =
        Label().apply {
            styleClass += "source-status-label"
            setOnMouseClicked { event ->
                if (event.button == MouseButton.PRIMARY) {
                    openMenu(event.screenX, event.screenY)
                    event.consume()
                }
            }
        }

    /** The item; the same node while attached, in the status bar while a status shows. */
    val node =
        HBox(label).apply {
            id = "source-status"
            // On the item itself: the editor's stylesheets apply to the text area only, not to the status bar beside it.
            stylesheets += SOURCE_STATUS_CSS
            alignment = Pos.CENTER_RIGHT
            HBox.setHgrow(this, Priority.ALWAYS)
        }

    /** The actions of the status shown; set before the label is in the bar to be clicked. */
    private var actions: List<StatusAction> = emptyList()
    private var item: AutoCloseable? = null
    private var menu: ContextMenu? = null

    /** The banner shown, its message and action labels, and the actions its buttons run now. */
    private var banner: AutoCloseable? = null
    private var bannerShown: Pair<String, List<String>>? = null
    private var bannerActions: List<StatusAction> = emptyList()

    override fun show(status: SourceStatus?) {
        if (status == null) {
            menu?.hide()
            item?.close()
            item = null
            showBanner(null)
            return
        }
        actions = status.actions
        label.text = status.label
        // A new tooltip uninstalls the old one, which closes it while it shows: keep it while its text stays.
        if (label.tooltip?.text != status.tooltip) label.tooltip = status.tooltip?.let(::Tooltip)
        if (item == null) item = editor.addStatusItem(node)
        showBanner(status.banner)
    }

    override fun keepLast() {
        val shown = item ?: return
        shown.close()
        item = editor.addStatusItem(node)
    }

    private fun openMenu(
        screenX: Double,
        screenY: Double,
    ) {
        if (actions.isEmpty()) return
        menu?.hide()
        menu =
            ContextMenu(
                *actions
                    .map { action ->
                        MenuItem(action.label).apply { setOnAction { action.run(editor) } }
                    }.toTypedArray(),
            ).also { it.show(label, screenX, screenY) }
    }

    private fun showBanner(wanted: SourceBanner?) {
        if (wanted == null) {
            bannerShown = null
            banner?.close()
            banner = null
            return
        }
        // The same message and labels: the same count of buttons, which run the newest actions.
        bannerActions = wanted.actions
        val shown = wanted.message to wanted.actions.map(StatusAction::label)
        if (shown == bannerShown) return
        bannerShown = shown
        banner?.close()
        val message = Label(wanted.message).apply { isWrapText = true }
        val buttons =
            wanted.actions.mapIndexed { index, action ->
                Button(action.label).apply {
                    id = "source-status-banner-action-$index"
                    isFocusTraversable = false
                    minWidth = Region.USE_PREF_SIZE
                    setOnAction { bannerActions[index].run(editor) }
                }
            }
        val node =
            HBox(message, Region().apply { HBox.setHgrow(this, Priority.ALWAYS) }, *buttons.toTypedArray()).apply {
                id = "source-status-banner"
                styleClass += listOf("editor-banner", "code-intelligence-banner")
                alignment = Pos.CENTER_LEFT
            }
        banner = editor.addBanner(node)
    }

    override fun close() {
        show(null)
    }
}
