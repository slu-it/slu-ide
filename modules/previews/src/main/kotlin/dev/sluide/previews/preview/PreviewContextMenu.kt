package dev.sluide.previews.preview

import dev.sluide.fileviewers.EditorMenuTarget
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.web.WebView

/**
 * The menu of a right-click on a node of the page of [webView] (its script's `contextmenu` listener, through
 * [PageBridge.contextMenu]): [items] for the node's source line, shown at the click, none when there are none. FX
 * thread.
 */
internal class PreviewContextMenu(
    private val webView: WebView,
    private val items: (EditorMenuTarget) -> List<MenuItem>,
) {
    private val menu = ContextMenu()

    /** Shows the menu for [line] at the viewport point ([x], [y]) in CSS pixels, which the page zoom scales. */
    fun show(
        line: Int,
        x: Double,
        y: Double,
    ) {
        menu.hide()
        val shown = items(EditorMenuTarget(line, 0, ""))
        if (shown.isEmpty()) return
        val point = webView.localToScreen(x * webView.zoom, y * webView.zoom) ?: return
        menu.items.setAll(shown)
        menu.show(webView, point.x, point.y)
    }
}
