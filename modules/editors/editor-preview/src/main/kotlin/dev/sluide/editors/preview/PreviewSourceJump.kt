package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditor
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
import netscape.javascript.JSException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * What the page says is under a point (`sluide.sourceAt`): the source [offset] of the character under it, if it is in a
 * text run (`data-o` plus the index in the run), and the [line] (0-based) of the block around it (`data-line`).
 */
internal class PageSourcePoint(
    val offset: Int?,
    val line: Int?,
)

private val MAPPER = JsonMapper()

/** The [PageSourcePoint] in the page's answer [json], or `null` if the page gave none or something else. */
internal fun parsePageSourcePoint(json: Any?): PageSourcePoint? {
    val node =
        try {
            MAPPER.readTree(json as? String ?: return null)
        } catch (_: JacksonException) {
            return null
        }
    val offset = node.count("o")
    val line = node.count("line")
    return if (offset == null && line == null) null else PageSourcePoint(offset, line)
}

/** The non-negative integer member [name], or `null`. */
private fun JsonNode.count(name: String): Int? = get(name)?.takeIf { it.isInt && it.intValue() >= 0 }?.intValue()

/**
 * The offset in [text] a double-click on [point] jumps to: the character's own while the page is [current] (its
 * text is the editor's, saved or caught up by the live preview), else, and when there is no run, the start of the
 * block's line; both clamped to the text. `null` if the page knows neither.
 */
internal fun sourceOffsetFor(
    point: PageSourcePoint,
    current: Boolean,
    text: String,
): Int? {
    val offset = point.offset
    if (offset != null && current) return offset.coerceAtMost(text.length)
    val line = point.line ?: return null
    var start = 0
    repeat(line) {
        val next = text.indexOf('\n', start)
        if (next < 0) return start
        start = next + 1
    }
    return start
}

/** What the page of this engine has under the point ([x], [y] in CSS pixels), `null` for a page that does not know. */
internal fun WebEngine.sourceAt(
    x: Double,
    y: Double,
): PageSourcePoint? {
    val script = "window.sluide && window.sluide.sourceAt ? window.sluide.sourceAt($x, $y) : null"
    // A page of the user's own (HTML) may define `window.sluide` as it likes.
    val answer =
        try {
            executeScript(script)
        } catch (_: JSException) {
            null
        }
    return parsePageSourcePoint(answer)
}

/** The line and column (both 0-based) of [offset] in [text], which is kept within it. */
internal fun positionOf(
    text: String,
    offset: Int,
): Pair<Int, Int> {
    val end = offset.coerceIn(0, text.length)
    val line = text.take(end).count { it == '\n' }
    return line to end - (text.lastIndexOf('\n', end - 1) + 1)
}

/**
 * Jumps to the source on a primary double-click on [webView] (the JavaFX `MouseEvent`, not a DOM event) while
 * [enabled]: asks the page for what is under the pointer (the point divided by the web view's zoom), and hands the
 * line and column of [sourceOffsetFor] to [showPosition]; nothing if the page knows no place there. The page's offsets
 * count only while it is [current] (shows the source's text).
 */
internal class DoubleClickJump(
    private val webView: WebView,
    private val source: CodeEditor,
    private val enabled: () -> Boolean,
    private val current: () -> Boolean,
    private val showPosition: (line: Int, column: Int) -> Unit,
) {
    init {
        webView.addEventFilter(MouseEvent.MOUSE_CLICKED) { event ->
            if (event.button == MouseButton.PRIMARY && event.clickCount == 2 && enabled()) {
                jump(event.x / webView.zoom, event.y / webView.zoom)
            }
        }
    }

    private fun jump(
        x: Double,
        y: Double,
    ) {
        val point = webView.engine.sourceAt(x, y) ?: return
        val text = source.text
        val offset = sourceOffsetFor(point, current(), text) ?: return
        val (line, column) = positionOf(text, offset)
        showPosition(line, column)
    }
}
