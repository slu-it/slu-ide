package dev.sluide.editors.preview

import javafx.event.Event
import javafx.event.EventHandler
import javafx.scene.Node
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.web.WebView
import org.testfx.api.FxRobot

/** Whether Shortcut is Cmd (macOS) rather than Ctrl. */
private val shortcutIsMeta = System.getProperty("os.name").startsWith("Mac")

/**
 * Fires a key press of [code] with the given modifiers at [target], as if it had the focus. Synthetic OS input is
 * avoided (docs/testing.md). Mirrors the helper of the same name in the tests of editor-core.
 */
fun FxRobot.press(
    target: Node,
    code: KeyCode,
    shortcut: Boolean = false,
    shift: Boolean = false,
    alt: Boolean = false,
) {
    interact { Event.fireEvent(target, keyPress(code, shift, shortcut = shortcut, alt = alt)) }
}

/** A key press of [code] with the given modifiers. Mirrors the helper of the same name in the tests of editor-core. */
fun keyPress(
    code: KeyCode,
    shift: Boolean = false,
    shortcut: Boolean = true,
    alt: Boolean = false,
): KeyEvent =
    KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, shortcut && !shortcutIsMeta, alt, shortcut && shortcutIsMeta)

/**
 * Whether WebKit would get the key press [event] in this web view: it is looked at after the filters the view has by
 * now, and goes no further, since a copy key that does get there can end the whole process. FX thread.
 */
fun WebView.wouldGet(event: KeyEvent): Boolean {
    var reached = false
    val last =
        EventHandler<KeyEvent> {
            reached = !it.isConsumed
            it.consume()
        }
    addEventFilter(KeyEvent.KEY_PRESSED, last)
    Event.fireEvent(this, event)
    removeEventFilter(KeyEvent.KEY_PRESSED, last)
    return reached
}
