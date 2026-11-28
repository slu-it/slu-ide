package dev.sluide.previews.preview

import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.input.ContextMenuEvent
import javafx.scene.web.WebView
import netscape.javascript.JSException

/**
 * The menu of a right-click on a node of the page of [webView]: on the platform's popup trigger (the right button,
 * Ctrl+click on macOS) it asks the page which node is under the pointer (`sluide.nodeOffsetAt`, its `data-offset`) and
 * shows [items] for that offset at the pointer; none when the page has no node there or there are no items. The page
 * itself gets no `contextmenu` event while the WebView's own menu is disabled, so the view handles the JavaFX event.
 * FX thread.
 */
internal class PreviewContextMenu(
    private val webView: WebView,
    private val items: (offset: Int) -> List<MenuItem>,
) {
    private val menu = ContextMenu()

    init {
        webView.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED) { event ->
            // The pointer's place in the view from its place on the screen: exact whatever the event's coordinates say.
            val local = webView.screenToLocal(event.screenX, event.screenY)
            // A key-triggered request has no pointer to ask the page about.
            if (!event.isKeyboardTrigger && local != null && show(local.x, local.y, event.screenX, event.screenY)) {
                event.consume()
            }
        }
    }

    /**
     * Shows the menu for the node under the point ([x], [y]) of the WebView, at the screen point ([screenX], [screenY]);
     * whether a node was there. The page zoom scales the point into the page's CSS pixels.
     */
    private fun show(
        x: Double,
        y: Double,
        screenX: Double,
        screenY: Double,
    ): Boolean {
        menu.hide()
        val offset = nodeOffsetAt(x / webView.zoom, y / webView.zoom) ?: return false
        val shown = items(offset)
        if (shown.isNotEmpty()) {
            menu.items.setAll(shown)
            menu.show(webView, screenX, screenY)
        }
        return true
    }

    /** The `data-offset` of the node under the page point, `null` for none (or a page without the function). */
    private fun nodeOffsetAt(
        x: Double,
        y: Double,
    ): Int? {
        val script = "window.sluide && window.sluide.nodeOffsetAt ? window.sluide.nodeOffsetAt($x, $y) : -1"
        // A page of the user's own (HTML) may define `window.sluide` as it likes.
        val answer =
            try {
                webView.engine.executeScript(script)
            } catch (_: JSException) {
                null
            }
        return (answer as? Number)?.toInt()?.takeIf { it >= 0 }
    }
}
