package dev.sluide.games.common.ui

import javafx.scene.control.Label
import javafx.scene.control.OverrunStyle
import javafx.scene.control.Tooltip
import javafx.scene.text.Text
import javafx.util.Subscription
import kotlin.math.ceil

/**
 * Gives the label one width whatever its text (ADR 0207: a toolbar group's width does not depend on changing text):
 * that of [widest] in the label's font, with its graphic and insets. Minimum, preferred and maximum width are the same,
 * for a text whose values are all known (a timer, a counter with a known maximum).
 */
internal fun Label.fixedWidth(widest: String) {
    followWidth(widest) { width ->
        minWidth = width
        prefWidth = width
        maxWidth = width
    }
}

/**
 * Gives the label the width of its [widest] regular value, for a text that can grow beyond it (a score): a longer text
 * is cut with an ellipsis (minimum width 0) and shown whole in a tooltip, which the label has only while it has a
 * text.
 */
internal fun Label.cutAtWidth(widest: String) {
    minWidth = 0.0
    textOverrun = OverrunStyle.ELLIPSIS
    followWidth(widest) { width ->
        prefWidth = width
        maxWidth = width
    }
    val full = Tooltip().also { it.textProperty().bind(textProperty()) }
    textProperty().subscribe { text ->
        val wanted = if (text.isNullOrEmpty()) null else full
        if (tooltip !== wanted) tooltip = wanted
    }
}

private fun Label.followWidth(
    widest: String,
    apply: (Double) -> Unit,
) {
    fun fix() {
        val text = Text(widest).also { it.font = font }.layoutBounds.width
        val graphicWidth = graphic?.let { it.prefWidth(-1.0) + graphicTextGap } ?: 0.0
        // 1 px covers the insets' snapping to the render scale on both sides (see GameZoomControls).
        apply(ceil(text + graphicWidth + insets.left + insets.right + 1.0))
    }
    // The font does not change with the padding alone (a pseudo-class keeps the style helper), so follow all three.
    fontProperty().subscribe { _ -> fix() }
    insetsProperty().subscribe { _ -> fix() }
    // An icon's size is final only after its CSS: follow the graphic's bounds, not only its being set.
    var graphicBounds: Subscription? = null
    graphicProperty().subscribe { graphic ->
        graphicBounds?.unsubscribe()
        graphicBounds = graphic?.layoutBoundsProperty()?.subscribe { _ -> fix() }
        fix()
    }
}

/**
 * The widest "hh:mm:ss" of a timer ([dev.sluide.games.common.formatTime]), digits at their widest. The ceiling: the
 * format has no hour limit, so a timer past 99 hours is cut (a game that long is not played).
 */
internal const val WIDEST_TIME = "88:88:88"

/** The widest whole seconds of Minesweeper's timer (raw seconds): beyond 99999 s (27 hours) it is cut. */
internal const val WIDEST_SECONDS = "88888"

/** The widest mines counter: a board has at most 1491 mines and as many flags below zero as 1499. */
internal const val WIDEST_COUNTER = "-8888"

/** The widest regular score of Solitaire. */
internal const val WIDEST_SCORE = "Score: 88,888"

/** The widest regular move count of Solitaire. */
internal const val WIDEST_MOVES = "Moves: 8888"
