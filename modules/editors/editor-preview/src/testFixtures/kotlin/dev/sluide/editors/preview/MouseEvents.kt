package dev.sluide.editors.preview

import javafx.event.Event
import javafx.event.EventType
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent

/** A primary-button mouse event of [type] at (1, 1), as the mouse makes it: only a press has the button down. */
fun primaryMouseEvent(type: EventType<MouseEvent>) =
    MouseEvent(
        type,
        1.0,
        1.0,
        1.0,
        1.0,
        MouseButton.PRIMARY,
        1,
        false,
        false,
        false,
        false,
        type == MouseEvent.MOUSE_PRESSED,
        false,
        false,
        false,
        false,
        true,
        null,
    )

/**
 * Fires the click event that ends [clickCount] clicks of [button] at ([x], [y]) of this view's web view, as a pointer
 * over it would (the point's scene and screen coordinates are the web view's own mapped); FX thread.
 */
fun PreviewFileView.clickAt(
    x: Double,
    y: Double,
    button: MouseButton = MouseButton.PRIMARY,
    clickCount: Int = 2,
) {
    val scene = webView.localToScene(x, y)
    val screen = webView.localToScreen(x, y)
    Event.fireEvent(
        webView,
        MouseEvent(
            MouseEvent.MOUSE_CLICKED,
            scene.x,
            scene.y,
            screen.x,
            screen.y,
            button,
            clickCount,
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            true,
            null,
        ),
    )
}
