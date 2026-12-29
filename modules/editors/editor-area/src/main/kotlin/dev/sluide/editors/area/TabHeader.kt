package dev.sluide.editors.area

import dev.sluide.editors.core.ViewActivity
import javafx.event.EventTarget
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.ProgressIndicator
import javafx.scene.control.Tooltip
import javafx.scene.input.MouseButton
import javafx.scene.layout.HBox
import javafx.scene.shape.Circle
import javafx.util.Subscription
import kotlin.math.abs

/** How far the mouse has to move with the button down before a tab header is dragged. */
private const val DRAG_THRESHOLD = 5.0

/** The style class of the marker a tab header shows for its view's [ViewActivity]. */
private const val ACTIVITY_MARKER = "tab-activity"

/** The style class of the icon a tab header shows before its title. */
internal const val TAB_ICON_STYLE_CLASS = "tab-icon"

private const val ACTIVITY_DOT_RADIUS = 3.5
private const val ATTENTION_DOT_RADIUS = 3.5

/** The style class of the dot a tab header shows while the tab is marked for attention. */
internal const val TAB_ATTENTION = "tab-attention"

/**
 * One tab: its title (with a tooltip) and a close button. Clicking it selects the tab, dragging it moves the tab,
 * right-clicking opens a menu with close actions.
 */
internal class TabHeader(
    val tab: EditorTab,
    private val strip: TabStrip,
) : HBox() {
    val menu: ContextMenu by lazy { strip.createMenu(tab) }

    /** The tooltip of the header, showing [EditorTab.tooltip]. */
    val tooltip: Tooltip

    /**
     * What the header follows of its tab; ended by [dispose]. The activity may be a constant shared by all views,
     * which would keep the header, and its tab's views, alive.
     */
    private val subscriptions = mutableListOf<Subscription>()

    /** Where the primary button was pressed, while it may still start a drag. */
    private var press: Press? = null

    init {
        styleClass += "editor-tab"
        // Positioned and sized by TabStrip.layoutChildren; the viewport Pane must not resize it to its pref size.
        isManaged = false
        val close =
            Button("×").apply {
                styleClass += "close-button"
                isFocusTraversable = false
                setOnAction { strip.closeTab(tab) }
            }
        val title = Label().apply { textProperty().bind(tab.title) }
        // Headers are unmanaged, so a longer or shorter title does not lay out the strip again by itself.
        title.textProperty().subscribe { _ -> strip.requestLayout() }
        val icon = tab.icon()?.apply { styleClass += TAB_ICON_STYLE_CLASS }
        if (icon != null) children.add(icon)
        children.addAll(title, close)
        tooltip = Tooltip(tab.tooltip)
        Tooltip.install(this, tooltip)
        if (tab is OpenFile) {
            // A file tab follows its file when it is renamed.
            subscriptions += tab.pathProperty.subscribe { _ -> tooltip.text = tab.tooltip }
        }
        subscriptions += tab.activity.subscribe(::showActivity)
        if (tab is OpenFile) {
            subscriptions +=
                bindTabLock(this, title, tab.editor.readOnlyMarked, { tab.editor.lockMarkerText }) {
                    strip.requestLayout()
                }
        }
        // Pressing the close button must not select the tab first. Consuming the press on the button instead
        // would keep the button from arming, so it would never fire.
        setOnMousePressed { event ->
            if (event.button == MouseButton.PRIMARY && !close.contains(event.target)) {
                strip.choose(tab)
                press = Press(event.sceneX, event.sceneY, event.x)
            }
        }
        setOnMouseDragged { event ->
            val press = press ?: return@setOnMouseDragged
            val moved =
                abs(event.sceneX - press.sceneX) > DRAG_THRESHOLD ||
                    abs(event.sceneY - press.sceneY) > DRAG_THRESHOLD
            strip.headerDragged(this, press.grab, moved, event.sceneX, event.sceneY)
        }
        setOnMouseReleased { event ->
            if (event.button != MouseButton.PRIMARY) return@setOnMouseReleased
            press = null
            strip.headerReleased(this, event.sceneX, event.sceneY)
        }
        setOnMouseClicked { if (it.button == MouseButton.MIDDLE) strip.closeTab(tab) }
        setOnContextMenuRequested { event ->
            menu.show(this, event.screenX, event.screenY)
            event.consume()
        }
    }

    /** Stops following the tab, once the header is no longer shown. */
    fun dispose() {
        press = null
        subscriptions.forEach { it.unsubscribe() }
        subscriptions.clear()
    }

    /** Shows [activity] as a marker before the title: a spinner while running, a red dot after a failure. */
    private fun showActivity(activity: ViewActivity) {
        children.removeIf { it.styleClass.contains(ACTIVITY_MARKER) }
        val marker =
            when (activity) {
                ViewActivity.NONE -> null
                ViewActivity.RUNNING -> ProgressIndicator().apply { styleClass += "tab-activity-running" }
                ViewActivity.FAILED -> Circle(ACTIVITY_DOT_RADIUS).apply { styleClass += "tab-activity-failed" }
            }
        if (marker != null) children.add(0, marker.apply { styleClass += ACTIVITY_MARKER })
        strip.requestLayout()
    }

    /** Shows the attention dot before the title, after the activity marker, or removes it. */
    fun showAttention(marked: Boolean) {
        val dot = children.firstOrNull { TAB_ATTENTION in it.styleClass }
        if (marked == (dot != null)) return
        if (marked) {
            val index = children.indexOfFirst { ACTIVITY_MARKER !in it.styleClass }
            children.add(index, Circle(ATTENTION_DOT_RADIUS).apply { styleClass += TAB_ATTENTION })
        } else {
            children.remove(dot)
        }
        strip.requestLayout()
    }

    private class Press(
        /** Where the primary button was pressed, in scene coordinates. */
        val sceneX: Double,
        val sceneY: Double,
        /** The pressed point's x in the header. */
        val grab: Double,
    )

    private fun Node.contains(target: EventTarget): Boolean =
        generateSequence(target as? Node) { it.parent }.any { it === this }
}
