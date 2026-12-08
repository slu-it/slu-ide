package dev.sluide.databases.ui

import javafx.scene.control.Label
import javafx.scene.control.Tooltip
import javafx.scene.text.Text
import kotlin.math.ceil

/**
 * Gives this label one width whatever its text (ADR 0207: a toolbar's width must not change with the text): that of
 * [widest] in the label's font with its padding, no minimum (unless [keepWidth]), an ellipsis for a longer text and
 * the whole text in a tooltip, which exists only while the text is not empty.
 */
internal fun Label.fixWidthTo(
    widest: String,
    /** Whether the label keeps its width against a narrow toolbar (no ellipsis unless the text is longer). */
    keepWidth: Boolean = false,
) {
    minWidth = 0.0

    fun fixWidth() {
        val measured = Text(widest).also { it.font = font }
        prefWidth = ceil(measured.layoutBounds.width + insets.left + insets.right)
        if (keepWidth) minWidth = prefWidth
    }
    // The font does not change with the padding alone, so follow both.
    fontProperty().subscribe { _ -> fixWidth() }
    insetsProperty().subscribe { _ -> fixWidth() }
    val full = Tooltip().also { it.textProperty().bind(textProperty()) }
    textProperty().subscribe { text ->
        val wanted = if (text.isNullOrEmpty()) null else full
        if (tooltip !== wanted) tooltip = wanted
    }
}
