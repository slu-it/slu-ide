package dev.sluide.previews.preview

import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.web.WebView

/**
 * The menu of a right-click on a node of the page of [webView] (its script's `contextmenu` listener, through
 * [PageBridge.contextMenu]): [items] for the node's source offset, shown at the click, none when there are none. FX
 * thread.
 */
internal class PreviewContextMenu(
    private val webView: WebView,
    private val items: (offset: Int) -> List<MenuItem>,
) {
    private val menu = ContextMenu()

    /**
     * Shows the menu for the node at [offset] of the saved text at the viewport point ([x], [y]) in CSS pixels, which
     * the page zoom scales.
     */
    fun show(
        offset: Int,
        x: Double,
        y: Double,
    ) {
        menu.hide()
        val shown = items(offset)
        if (shown.isEmpty()) return
        val point = webView.localToScreen(x * webView.zoom, y * webView.zoom) ?: return
        menu.items.setAll(shown)
        menu.show(webView, point.x, point.y)
    }
}
