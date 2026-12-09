package dev.sluide.editors.preview

import javafx.application.Platform
import javafx.scene.web.WebEngine

/**
 * Where the page of a [PreviewFileView] is scrolled: side by side, a [preview] that [syncs its scroll][Preview.syncsScroll]
 * brings the source's [topLine] to the top of the page ([sync]); a page loaded anew goes there, or, otherwise, back to
 * where the page before it was ([remember], [restore]). Only while the view's own page [is loaded][isLoaded]. FX thread.
 */
internal class PreviewScroll(
    private val engine: WebEngine,
    private val preview: Preview,
    private val mode: () -> PreviewMode,
    private val topLine: () -> Int,
    private val isLoaded: () -> Boolean,
) {
    private var syncPending = false

    /** Scroll position of the preview to restore after rendering, when the preview is shown alone. */
    private var previewScrollY = 0.0

    /** Remembers where the page is scrolled to, if it is loaded, to scroll there again after rendering. */
    fun remember() {
        // A page with scripts may redefine scrollY.
        if (isLoaded()) previewScrollY = (engine.executeScript("window.scrollY") as? Number)?.toDouble() ?: 0.0
    }

    /** Scrolls the page that just loaded to where it belongs. */
    fun restore() {
        if (!preview.syncsScroll || mode() == PreviewMode.PREVIEW) {
            engine.executeScript("window.scrollTo(0, $previewScrollY)")
        } else {
            sync()
        }
    }

    /** Side by side, scrolls the preview to the source's top line; calls before it ran are merged into one. */
    fun sync() {
        if (syncPending) return
        syncPending = true
        Platform.runLater {
            syncPending = false
            val top = topLine()
            if (preview.syncsScroll && mode() == PreviewMode.SPLIT && isLoaded() && top >= 0) {
                engine.executeScript("sluide.scrollToLine($top)")
            }
        }
    }
}
