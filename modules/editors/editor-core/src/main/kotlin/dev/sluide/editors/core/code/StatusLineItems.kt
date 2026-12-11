package dev.sluide.editors.core.code

import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.StatusLineChoices
import dev.sluide.editors.core.StatusMetric
import javafx.collections.FXCollections
import javafx.collections.ObservableSet
import javafx.scene.Cursor
import javafx.scene.control.Label
import javafx.scene.control.Tooltip
import javafx.scene.input.MouseButton
import javafx.scene.layout.Region.USE_PREF_SIZE
import javafx.util.Subscription
import org.fxmisc.richtext.CodeArea
import java.text.NumberFormat

/**
 * The core items of a file editor's [line] (ADR 0213): the caret position, characters and lines of [area]'s text,
 * the encoding and line endings [formatItems] and the words and size [countItems], attached when the view gets its
 * first host ([attach]) and following the window's [StatusLineChoices] (choices of the view's own without the
 * service). A click on the caret position runs [goToLine]; [textChanged] runs an action after every change of the text
 * until its handle is closed. Numbers are grouped as [format] does. FX thread.
 */
internal class StatusLineItems(
    private val area: CodeArea,
    private val line: StatusLine,
    private val textChanged: (() -> Unit) -> AutoCloseable,
    private val goToLine: () -> Unit,
    private val formatItems: FormatStatusItems,
    private val countItems: DocumentCountItems,
    private val format: NumberFormat = NumberFormat.getIntegerInstance(),
) {
    private val caret =
        metric("status-caret").apply {
            tooltip = Tooltip("Go to Line (${GoToLine.KEYS.displayText})")
            cursor = Cursor.HAND
            setOnMouseClicked { event ->
                if (event.button == MouseButton.PRIMARY) {
                    event.consume()
                    goToLine()
                }
            }
        }
    private val characters = metric("status-characters")
    private val lines = metric("status-lines")
    private val subscriptions = mutableListOf<Subscription>()

    /** Whether attached or disposed: either way, a host attaches nothing. */
    private var attached = false

    /** Shows the items in the line and follows the choices of [host]'s window, unless attached before or disposed. */
    fun attach(host: FileViewHost?) {
        if (attached || host == null) return
        attached = true
        val choices = host.windowService(StatusLineChoices::class.java) ?: LocalStatusLineChoices()
        subscriptions += line.follow(choices)
        val items =
            mapOf(
                StatusMetric.CARET to caret,
                StatusMetric.CHARACTERS to characters,
                StatusMetric.LINES to lines,
            )
        for ((metric, item) in items) subscriptions += Subscription(line.putMetric(metric, item)::close)
        subscriptions += formatItems.attach(line)
        subscriptions += countItems.attach(line, textChanged)
        subscriptions += area.currentParagraphProperty().subscribe { _ -> showCaret() }
        subscriptions += area.caretColumnProperty().subscribe { _ -> showCaret() }
        subscriptions += area.selectionProperty().subscribe { _ -> showCharacters() }
        val changes =
            textChanged {
                showCharacters()
                showLines()
            }
        subscriptions += Subscription(changes::close)
        showLines()
    }

    /** Stops following the text, the caret and the choices, which may outlive the view. */
    fun dispose() {
        attached = true
        subscriptions.forEach(Subscription::unsubscribe)
    }

    private fun showCaret() {
        caret.text = caretLabel(area.currentParagraph + 1, area.caretColumn + 1)
    }

    private fun showCharacters() {
        characters.text = charactersLabel(area.length, area.selection.length, format)
    }

    private fun showLines() {
        lines.text = linesLabel(area.paragraphs.size, format)
    }

    private fun metric(styleClass: String) = statusMetric(styleClass)
}

/** A label for a status metric: styled as one, with [styleClass] to find it by, and never shrunk below its text. */
internal fun statusMetric(styleClass: String) =
    Label().apply {
        this.styleClass += listOf("status-metric", styleClass)
        minWidth = USE_PREF_SIZE
    }

/** The choices of a view whose window has no [StatusLineChoices]: nothing hidden, until chosen in its own menu. */
internal class LocalStatusLineChoices : StatusLineChoices {
    override val hidden: ObservableSet<StatusMetric> = FXCollections.observableSet()
}

/** The caret position item: `Ln 12, Col 5`, both 1-based and not grouped, as Go to Line takes them. */
internal fun caretLabel(
    line: Int,
    column: Int,
): String = "Ln $line, Col $column"

/** The characters item: `8,020 chars` (`1 char`), with [selected] ones `310 of 8,020 chars`; digits grouped by [format]. */
internal fun charactersLabel(
    length: Int,
    selected: Int,
    format: NumberFormat,
): String {
    val total = "${format.format(length.toLong())} ${if (length == 1) "char" else "chars"}"
    return if (selected > 0) "${format.format(selected.toLong())} of $total" else total
}

/** The lines item: `412 lines` (`1 line`), digits grouped by [format]. */
internal fun linesLabel(
    lines: Int,
    format: NumberFormat,
): String = "${format.format(lines.toLong())} ${if (lines == 1) "line" else "lines"}"
