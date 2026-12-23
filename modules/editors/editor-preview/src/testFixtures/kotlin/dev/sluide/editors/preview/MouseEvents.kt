package dev.sluide.editors.preview

import javafx.event.Event
import javafx.event.EventType
import javafx.scene.Node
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
 * over it would (the point's scene and screen coordinates are the web view's own mapped); a pointer that moved between
 * press and release is not [stillSincePress]. FX thread.
 */
fun PreviewFileView.clickAt(
    x: Double,
    y: Double,
    button: MouseButton = MouseButton.PRIMARY,
    clickCount: Int = 2,
    stillSincePress: Boolean = true,
) = fireAt(MouseEvent.MOUSE_CLICKED, x, y, button, clickCount, stillSincePress, popupTrigger = false)

/**
 * Fires the press of [button] at ([x], [y]) of this view's web view, as [clickAt] does its click; a press that opens a
 * context menu on this platform is a [popupTrigger]. The first press of a click: the scene marks a press still since
 * the press only when it follows one at the same place (the second of a double-click). FX thread.
 */
fun PreviewFileView.pressAt(
    x: Double,
    y: Double,
    button: MouseButton = MouseButton.PRIMARY,
    popupTrigger: Boolean = false,
) = fireAt(MouseEvent.MOUSE_PRESSED, x, y, button, 1, stillSincePress = false, popupTrigger)

/** Fires the release of [button] at ([x], [y]) of this view's web view, as [pressAt] does its press. FX thread. */
fun PreviewFileView.releaseAt(
    x: Double,
    y: Double,
    button: MouseButton = MouseButton.PRIMARY,
) = fireAt(MouseEvent.MOUSE_RELEASED, x, y, button, 1, true, popupTrigger = false)

private fun PreviewFileView.fireAt(
    type: EventType<MouseEvent>,
    x: Double,
    y: Double,
    button: MouseButton,
    clickCount: Int,
    stillSincePress: Boolean,
    popupTrigger: Boolean,
) = webView.fireMouseAt(type, x, y, button, clickCount, stillSincePress, popupTrigger)

/**
 * Fires a mouse event of [type] at ([x], [y]) of this node, as a pointer over it makes it: a move or an exit has no
 * [button], only a press and a drag have it down. FX thread.
 */
fun Node.fireMouseAt(
    type: EventType<MouseEvent>,
    x: Double,
    y: Double,
    button: MouseButton = MouseButton.NONE,
    clickCount: Int = 0,
    stillSincePress: Boolean = false,
    popupTrigger: Boolean = false,
) {
    val scene = localToScene(x, y)
    val screen = localToScreen(x, y)
    val pressed = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED
    Event.fireEvent(
        this,
        MouseEvent(
            type,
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
            pressed && button == MouseButton.PRIMARY,
            pressed && button == MouseButton.MIDDLE,
            pressed && button == MouseButton.SECONDARY,
            false,
            popupTrigger,
            stillSincePress,
            null,
        ),
    )
}
