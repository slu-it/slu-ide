package dev.sluide.editors.core.code

import dev.sluide.editors.core.StatusMetric
import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.TextEncoding
import javafx.beans.binding.Bindings
import javafx.beans.value.ObservableBooleanValue
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.Tooltip
import javafx.scene.input.MouseButton
import javafx.stage.PopupWindow
import javafx.util.Subscription

/**
 * The encoding and line endings items of a file editor's status line (ADR 0213), showing the [format] a view saves
 * in. A click on a Windows-1252 file's encoding offers [convertEncoding], one on the line endings [convertLineEnding]
 * (to the other ending); both are disabled in their menu while [locked] (the view is read-only, as the encoding
 * banner's button is) and the line endings also while the file has no encoding (it is shown read-only). The actions
 * return the focus to the text. FX thread.
 */
internal class FormatStatusItems(
    private val format: SavedFormat,
    private val locked: ObservableBooleanValue,
    private val convertEncoding: () -> Unit,
    private val convertLineEnding: () -> Unit,
) {
    private val encoding = statusMetric("status-encoding")
    private val endings = statusMetric("status-line-endings")
    private val encodingMenu = menu("Convert to UTF-8", locked, convertEncoding)
    private val endingsItem = MenuItem()
    private val endingsMenu = ContextMenu(endingsItem)

    init {
        endingsItem.disableProperty().bind(Bindings.or(locked, format.encodingProperty.isNull))
        endingsItem.setOnAction { convertLineEnding() }
        endings.cursor = Cursor.HAND
        endings.setOnMouseClicked { event ->
            if (event.button == MouseButton.PRIMARY) {
                event.consume()
                endingsItem.text = "Convert to ${lineEndingLabel(format.lineEndingTarget)}"
                endingsMenu.showAbove(endings)
            }
        }
        encoding.setOnMouseClicked { event ->
            if (event.button == MouseButton.PRIMARY && convertible()) {
                event.consume()
                encodingMenu.showAbove(encoding)
            }
        }
    }

    /** Shows the items in [line] and keeps them current until the returned subscription is unsubscribed. */
    fun attach(line: StatusLine): Subscription {
        val handles =
            listOf(
                line.putMetric(StatusMetric.ENCODING, encoding),
                line.putMetric(StatusMetric.LINE_ENDINGS, endings),
            )
        val encodingFollow = format.encodingProperty.subscribe { _ -> showEncoding() }
        val lockFollow = locked.subscribe { _ -> showEncoding() }
        val endingFollow = format.lineEndingProperty.subscribe { ending -> endings.text = lineEndingLabel(ending) }
        return Subscription {
            handles.forEach(AutoCloseable::close)
            encodingFollow.unsubscribe()
            lockFollow.unsubscribe()
            endingFollow.unsubscribe()
        }
    }

    private fun convertible() = format.encodingProperty.get() == TextEncoding.WINDOWS_1252

    private fun showEncoding() {
        val current = format.encodingProperty.get()
        encoding.text = encodingLabel(current)
        encoding.cursor = if (convertible()) Cursor.HAND else null
        encoding.tooltip =
            when {
                current == null -> Tooltip("The file is not valid UTF-8 nor Windows-1252; it is shown read-only.")
                current != TextEncoding.WINDOWS_1252 -> null
                locked.value -> Tooltip("The file is read-only, so it cannot be converted.")
                else -> Tooltip("Click to convert the file to UTF-8")
            }
        endings.tooltip =
            Tooltip(
                if (locked.value || current == null) {
                    "The file is read-only, so its line endings cannot be converted."
                } else {
                    "Click to convert the line endings"
                },
            )
    }

    private fun menu(
        text: String,
        disabled: ObservableBooleanValue,
        action: () -> Unit,
    ) = ContextMenu(
        MenuItem(text).apply {
            disableProperty().bind(disabled)
            setOnAction { action() }
        },
    )
}

/**
 * Shows this menu just above [item], its right edge at the item's: the items stand at the right end of the line, where
 * a menu opening to the right would hang past the window.
 */
private fun ContextMenu.showAbove(item: Node) {
    anchorLocation = PopupWindow.AnchorLocation.CONTENT_BOTTOM_RIGHT
    val corner = item.localToScreen(item.layoutBounds.maxX, item.layoutBounds.minY)
    show(item, corner.x, corner.y)
}

/** The encoding item's text: `UTF-8`, `Windows-1252`, or `Invalid UTF-8` for a file that is no encoding (`null`). */
internal fun encodingLabel(encoding: TextEncoding?): String = if (encoding == null) "Invalid UTF-8" else encoding.label

/** The line endings item's text: `LF`, `CRLF` or `CR`. */
internal fun lineEndingLabel(ending: LineEnding): String = ending.name
