package dev.sluide.testruns.ui

import javafx.application.Platform
import javafx.beans.value.ObservableValue
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.ScrollBar
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.ScrollEvent
import javafx.scene.layout.StackPane
import javafx.util.Subscription
import org.fxmisc.flowless.VirtualizedScrollPane
import org.fxmisc.richtext.StyleClassedTextArea
import org.fxmisc.richtext.model.ReadOnlyStyledDocument
import org.fxmisc.richtext.model.StyleSpansBuilder
import org.fxmisc.richtext.model.TwoDimensional
import org.fxmisc.richtext.util.UndoUtils
import java.nio.file.Path

/**
 * The output side of the Tests tab: a run's log or a test's own output, one paragraph per line, in a read-only
 * RichTextFX area (virtualized: the log keeps up to 50 000 lines; selectable, Shortcut+C copies). `path:line[:column]`
 * places whose path [resolve] finds are underlined links; a click on one calls [open] with the file and the 1-based
 * line. The log is followed while it is scrolled to its end: a scroll up or a drag of the scroll bar stops that, a
 * scroll back to the end starts it again. FX thread.
 */
internal class OutputPane(
    private val resolve: (String) -> Path?,
    private val open: (file: Path, line: Int) -> Unit,
) {
    val area =
        StyleClassedTextArea().apply {
            styleClass += "tests-output"
            // Not editable: RichTextFX then shows no caret either.
            isEditable = false
            // Read-only: an undo history would only keep every text the pane showed.
            undoManager = UndoUtils.noOpUndoManager()
        }

    private val scroll = VirtualizedScrollPane(area)

    /** Shown in place of the text for a test without output. */
    val noOutput = Label("No output.").apply { styleClass += "tests-no-output" }

    val node: Node = StackPane(scroll, noOutput)

    /** The lines the area holds; `0` for an empty text, which still is one empty paragraph. */
    private var lines = 0

    /** Follows what is shown: the log's list or a test's output. */
    private var source: Subscription = Subscription.EMPTY

    /** The log shown, `null` while a test's output is. */
    private var shownLog: ObservableList<String>? = null

    /** Whether lines added to the log scroll it to its end; a scroll by the user decides anew. */
    private var following = true

    init {
        noOutput.isVisible = false
        scroll.addEventFilter(ScrollEvent.SCROLL) { userScrolled(up = it.deltaY > 0) }
        // Any key and any release: a drag selection or a key may have scrolled to the end without a scroll event.
        scroll.addEventFilter(KeyEvent.KEY_PRESSED) { userScrolled(up = it.code in UP_KEYS) }
        scroll.addEventFilter(MouseEvent.MOUSE_PRESSED) { if (onScrollBar(it)) following = false }
        scroll.addEventFilter(MouseEvent.MOUSE_RELEASED) { userScrolled(up = false) }
        area.addEventHandler(MouseEvent.MOUSE_MOVED) {
            area.cursor = if (linkAt(it) != null) Cursor.HAND else Cursor.TEXT
        }
        area.addEventHandler(MouseEvent.MOUSE_CLICKED) {
            if (it.button == MouseButton.PRIMARY && it.isStillSincePress && area.selection.length == 0) {
                linkAt(it)?.let { (file, line) -> open(file, line) }
            }
        }
    }

    /**
     * Shows [log] and follows it as it grows at the end and loses lines at the start, scrolled to its end. The log
     * shown already stays as it is.
     */
    fun showLog(log: ObservableList<String>) {
        if (log === shownLog) return
        shownLog = log
        source.unsubscribe()
        showLines(log)
        noOutput.isVisible = false
        following = true
        scrollToEnd()
        val listener =
            ListChangeListener<String> { change ->
                while (change.next()) {
                    if (change.wasRemoved()) remove(change.from, change.from + change.removedSize)
                    if (change.wasAdded()) insert(change.from, change.addedSubList)
                }
                if (following) scrollToEnd()
            }
        log.addListener(listener)
        source = Subscription { log.removeListener(listener) }
    }

    /** Shows [text], a test's output, from its start as it changes; "No output." while it is empty. */
    fun showText(text: ObservableValue<String>) {
        shownLog = null
        source.unsubscribe()
        source =
            text.subscribe { shown ->
                showLines(if (shown.isEmpty()) emptyList() else shown.split("\n"))
                noOutput.isVisible = shown.isEmpty()
                area.showParagraphAtTop(0)
            }
    }

    /** Stops following what is shown. */
    fun dispose() = source.unsubscribe()

    private fun showLines(shown: List<String>) {
        if (lines > 0) remove(0, lines)
        // Inserting no lines is an empty edit.
        insert(0, shown)
    }

    private fun insert(
        index: Int,
        added: List<String>,
    ) {
        apply(lineInsertion(lines, index, added, ::lengthOf))
        lines += added.size
        val spans = linkSpans(added) { resolve(it) != null }
        if (spans.isEmpty()) return
        val styles = StyleSpansBuilder<Collection<String>>()
        var at = 0
        for ((start, end) in spans) {
            if (start > at) styles.add(emptyList(), start - at)
            styles.add(LINK_STYLE, end - start)
            at = end
        }
        area.setStyleSpans(area.getAbsolutePosition(index, 0), styles.create())
    }

    private fun remove(
        from: Int,
        to: Int,
    ) {
        apply(lineRemoval(lines, from, to, ::lengthOf))
        lines -= to - from
    }

    /** Edits the content, not through the area, whose edits move the caret to the edit and drop the selection. */
    private fun apply(edit: LinesEdit) =
        area.content.replace(
            area.getAbsolutePosition(edit.fromLine, edit.fromColumn),
            area.getAbsolutePosition(edit.toLine, edit.toColumn),
            ReadOnlyStyledDocument.fromString(
                edit.text,
                area.initialParagraphStyle,
                area.initialTextStyle,
                area.segOps,
            ),
        )

    private fun lengthOf(line: Int) = area.getParagraphLength(line)

    /** The file and line of the link under the mouse, `null` beside the text or over a place that does not resolve. */
    private fun linkAt(event: MouseEvent): Pair<Path, Int>? {
        val offset = area.hit(event.x, event.y).characterIndex
        if (offset.isEmpty) return null
        val position = area.offsetToPosition(offset.asInt, TwoDimensional.Bias.Forward)
        val text = area.getParagraph(position.major).text
        return outputLinks(text)
            .firstOrNull { position.minor >= it.start && position.minor < it.end }
            ?.let { link -> resolve(link.path)?.let { it to link.line } }
    }

    private fun scrollToEnd() = area.showParagraphAtBottom(area.paragraphs.size - 1)

    /**
     * A scroll by the user, a key or a mouse release: one [up] stops following at once, before lines that come with it
     * scroll back to the end; any one follows again if it shows the end once it is laid out.
     */
    private fun userScrolled(up: Boolean) {
        if (up) following = false
        Platform.runLater {
            scroll.layout()
            if (area.lastVisibleParToAllParIndex() == area.paragraphs.size - 1) following = true
        }
    }

    private fun onScrollBar(event: MouseEvent): Boolean =
        generateSequence(event.target as? Node) { it.parent }.any { it is ScrollBar }

    private companion object {
        val LINK_STYLE = listOf("tests-link")
        val UP_KEYS = setOf(KeyCode.PAGE_UP, KeyCode.HOME, KeyCode.UP)
    }
}
