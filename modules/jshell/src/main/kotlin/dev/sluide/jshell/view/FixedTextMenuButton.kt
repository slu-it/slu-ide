package dev.sluide.jshell.view

import javafx.scene.control.MenuButton
import javafx.scene.text.Text
import kotlin.math.ceil

/**
 * A menu button whose preferred width is that of [widest] as its text, whatever its text is (ADR 0207: a group's width
 * must not depend on changing text); a longer text is cut with an ellipsis when the row is narrower.
 */
internal class FixedTextMenuButton(
    text: String,
    private val widest: String,
) : MenuButton(text) {
    override fun computePrefWidth(height: Double): Double =
        super.computePrefWidth(height) - textWidth(text.orEmpty()) + textWidth(widest)

    private fun textWidth(text: String): Double = ceil(Text(text).also { it.font = font }.layoutBounds.width)
}
