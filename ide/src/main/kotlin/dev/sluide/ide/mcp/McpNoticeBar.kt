package dev.sluide.ide.mcp

import dev.sluide.editors.area.EditorTab
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.Tooltip
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.text.Text
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignC
import org.kordamp.ikonli.materialdesign2.MaterialDesignR

private const val MAX_LINES = 3
private const val TOOLTIP_WIDTH = 500.0
private const val TOOLTIP_HEIGHT = 600.0

/** Line breaks and the blanks around them. */
private val LINE_BREAKS = Regex("\\s*[\\n\\u2028\\u2029]\\s*")

/** The message as the row shows it: in one paragraph, so that line breaks do not use up its lines. */
internal fun noticeText(message: String): String = message.trim().replace(LINE_BREAKS, " ")

/**
 * The notice row of a window (ADR 0220): the latest message an agent sent with `notify`, under the session tab's name,
 * with Show, which calls [select] for that tab, and a button that hides the row. Show is there only while the tab is
 * one of the open [tabs]; the row lets go of a closed one. Hidden until there is a message. The message wraps to at
 * most three lines; its tooltip has all of it. Neither button takes the focus.
 */
internal class McpNoticeBar(
    private val tabs: ObservableList<EditorTab>,
    private val select: (EditorTab) -> Unit,
) : HBox() {
    private var tab: EditorTab? = null
    private val name =
        Label().apply {
            id = "mcp-notice-title"
            styleClass += "mcp-notice-title"
            minWidth = Region.USE_PREF_SIZE
        }
    private val message =
        Label().apply {
            id = "mcp-notice-message"
            isWrapText = true
            maxWidth = Double.MAX_VALUE
        }
    private val show =
        Button("Show").apply {
            id = "mcp-notice-show"
            isFocusTraversable = false
            minWidth = Region.USE_PREF_SIZE
            setOnAction { tab?.let(select) }
        }
    private val close =
        Button(null, FontIcon(MaterialDesignC.CLOSE)).apply {
            id = "mcp-notice-close"
            isFocusTraversable = false
            minWidth = Region.USE_PREF_SIZE
            tooltip = Tooltip("Dismiss")
            setOnAction { setShown(false) }
        }

    init {
        styleClass += "mcp-notice-bar"
        setHgrow(message, Priority.ALWAYS)
        children.addAll(FontIcon(MaterialDesignR.ROBOT_OUTLINE), name, message, show, close)
        message.fontProperty().subscribe { font ->
            val line = Text("Ag").apply { this.font = font }.layoutBounds.height
            // Half a line more than the lines, so that rounding never costs the last one.
            message.maxHeight = line * (MAX_LINES + 0.5)
        }
        setShown(false)
        tabs.addListener(ListChangeListener { offerShow(tab) })
    }

    /** Shows [text] of the session whose tab is [tab] (`null`: it has none) and is called [title]. */
    fun display(
        tab: EditorTab?,
        title: String,
        text: String,
    ) {
        name.text = title
        message.text = noticeText(text)
        message.tooltip =
            Tooltip(text).apply {
                isWrapText = true
                maxWidth = TOOLTIP_WIDTH
                maxHeight = TOOLTIP_HEIGHT
            }
        offerShow(tab)
        setShown(true)
    }

    /** Offers Show for [candidate] while it is open. */
    private fun offerShow(candidate: EditorTab?) {
        tab = candidate.takeIf { it in tabs }
        show.isVisible = tab != null
        show.isManaged = tab != null
    }

    private fun setShown(shown: Boolean) {
        isVisible = shown
        isManaged = shown
    }
}
