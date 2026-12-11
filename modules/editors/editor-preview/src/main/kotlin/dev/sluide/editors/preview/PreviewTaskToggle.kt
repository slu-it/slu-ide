package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.OffsetEdit
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
import netscape.javascript.JSException

/** The source line in the page's answer to `sluide.taskBoxAt`: a non-negative integer, else null (no task box). */
internal fun taskLineOf(answer: Any?): Int? = (answer as? Int)?.takeIf { it >= 0 }

/**
 * The source line of the task item whose box the page of this engine has at the point ([x], [y] in CSS pixels), or
 * null.
 */
internal fun WebEngine.taskBoxAt(
    x: Double,
    y: Double,
): Int? {
    val script = "window.sluide && window.sluide.taskBoxAt ? window.sluide.taskBoxAt($x, $y) : -1"
    // A page of the user's own (HTML) may define `window.sluide` as it likes.
    val answer =
        try {
            executeScript(script)
        } catch (_: JSException) {
            null
        }
    return taskLineOf(answer)
}

/**
 * The edit of [text] that flips the [box] of a clicked task item, the one character between its brackets: a space if
 * it is checked, else `x`. Null unless the page is [current] (its lines are those of [text]), and when [box] finds
 * none or one that is not `[`, one character, `]` within [text]. [box] is asked only while current. Whether the
 * source can be edited is its own to say (`CodeEditor.applyEditsInPlace`).
 */
internal fun taskToggleEdit(
    current: Boolean,
    text: String,
    box: () -> TaskBox?,
): OffsetEdit? {
    if (!current) return null
    val (start, end, checked) = box() ?: return null
    if (start < 0 || end > text.length || end != start + 3) return null
    if (text[start] != '[' || text[end - 1] != ']') return null
    return OffsetEdit(start + 1, start + 2, if (checked) " " else "x")
}

/**
 * Whether [event] is a plain click, the only one that flips a task box: of the primary button, with no modifier held
 * (Shift, Control, Alt, Meta), the pointer not moved since the press (a drag released over a box is no click).
 */
internal fun isPlainClick(event: MouseEvent): Boolean =
    event.button == MouseButton.PRIMARY &&
        event.isStillSincePress &&
        !(event.isShiftDown || event.isControlDown || event.isAltDown || event.isMetaDown)

/**
 * Flips a task item's box in the source on a plain click ([isPlainClick]) of any count on its box in [webView] while
 * [enabled]: the JavaFX `MouseEvent`, not a DOM event, and not after a press that opened the context menu (a popup
 * trigger); the point divided by the web view's zoom, as [DoubleClickJump] does. The click is consumed, which keeps
 * the other JavaFX handlers off it; WebKit has had the press and release already, so the page's boxes are `disabled`
 * inputs that never flip themselves. [taskBox] finds the box of the item on the page's line (`sluide.taskBoxAt`),
 * [taskToggleEdit] decides while the page is [current], and the edit goes into [source] like typing, without moving
 * caret, selection or scroll; [toggled] is told after it if the source took it.
 */
internal class PreviewTaskToggle(
    private val webView: WebView,
    private val source: CodeEditor,
    private val enabled: () -> Boolean,
    private val taskBox: (text: String, line: Int) -> TaskBox?,
    private val current: () -> Boolean,
    private val toggled: () -> Unit,
) {
    /** Whether the last press was the context-menu gesture (macOS: Ctrl+click), whose click flips nothing. */
    private var pressOpensMenu = false

    init {
        webView.addEventFilter(MouseEvent.MOUSE_PRESSED) { event -> pressOpensMenu = event.isPopupTrigger }
        webView.addEventFilter(MouseEvent.MOUSE_CLICKED) { event ->
            if (enabled() && isPlainClick(event) && !pressOpensMenu) {
                val line = webView.engine.taskBoxAt(event.x / webView.zoom, event.y / webView.zoom)
                if (line != null) {
                    event.consume()
                    toggle(line)
                }
            }
        }
    }

    private fun toggle(line: Int) {
        val text = source.text
        val edit = taskToggleEdit(current(), text) { taskBox(text, line) } ?: return
        // A locked or read-only source refuses.
        if (source.applyEditsInPlace(listOf(edit))) toggled()
    }
}
