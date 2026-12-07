package dev.sluide.editors.preview

import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.input.DragEvent
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseEvent
import javafx.scene.layout.VBox
import javafx.scene.web.WebView

/**
 * The notice shown over a stopped preview with its "Show the page again" button ([resume]), and the record of the
 * user's last input in the preview: a navigation right after it is the user's, not the page's.
 */
internal class PreviewNotice(
    resume: () -> Unit,
) {
    val label = Label().apply { isWrapText = true }

    val node =
        VBox(
            label,
            Button("Show the page again").apply { setOnAction { resume() } },
        ).apply {
            styleClass += "preview-notice"
            isVisible = false
        }

    /** When the user last pressed a mouse button or key in the preview, or dropped something onto it. */
    private var lastInput: Long? = null

    /** Records the user's input in [webView]. */
    fun watch(webView: WebView) {
        for (type in listOf(MouseEvent.MOUSE_PRESSED, KeyEvent.KEY_PRESSED, DragEvent.DRAG_DROPPED)) {
            webView.addEventFilter(type) { lastInput = System.nanoTime() }
        }
    }

    fun show(why: String) {
        label.text = why
        node.isVisible = true
    }

    fun hide() {
        node.isVisible = false
    }

    /** Whether the user just pressed a mouse button or key in the preview, or dropped something; it counts once. */
    fun isUserInput(): Boolean {
        val input = lastInput ?: return false
        lastInput = null
        return System.nanoTime() - input < USER_NAVIGATION_NANOS
    }
}

/** How soon after the user's input a navigation counts as the user's: following a link takes a moment. */
private const val USER_NAVIGATION_NANOS = 2_000_000_000L
