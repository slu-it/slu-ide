package dev.sluide.editors.core

import javafx.scene.control.Labeled
import javafx.scene.control.MenuButton
import javafx.scene.control.OverrunStyle
import javafx.scene.control.SkinBase
import javafx.scene.control.Tooltip
import javafx.scene.layout.Region
import javafx.scene.text.Text
import javafx.util.Subscription
import kotlin.math.ceil

/**
 * Gives the control one width whatever its text (ADR 0207: a toolbar group's width does not depend on changing text),
 * for a text whose values are all known (a timer, a counter, a zoom level): minimum, preferred and maximum width are
 * the width of the widest of [widest] and [more] as the control draws it. A value wider than the widest given is cut
 * with an ellipsis and no tooltip; use [cutAtWidth] when that can happen. Call it once per control, on the FX thread.
 *
 * The width counts the control's font, insets, graphic and graphic-text gap (a graphic beside the text), for a
 * `MenuButton` or `SplitMenuButton` also the padding of its skin's label and its arrow button, plus 1 px for snapping,
 * and follows each of them as CSS or code changes it. Not measured: `-fx-label-padding`, a font that CSS gives a menu
 * button's inner label apart from the button, a width that CSS sets on a menu button's arrow or arrow button, and a
 * change of the render scale. Turns mnemonic parsing off, since an
 * underscore would be measured but not drawn; a menu button's items too, also those added later (not the items of a
 * submenu).
 */
fun Labeled.fixedWidth(
    widest: String,
    vararg more: String,
) {
    followWidth(arrayOf(widest, *more)) { width ->
        minWidth = width
        prefWidth = width
        maxWidth = width
    }
}

/**
 * Gives the control the width of the widest of its regular values [widest] and [more], for a text that can grow beyond
 * them (a status, a message, a picker): a longer text is cut with an ellipsis (minimum width 0). With [textTooltip] the
 * whole text shows in a tooltip, which the control has only while its text is not empty; without it the tooltip is
 * left to the caller. The width is measured as by [fixedWidth]. Call it once per control, on the FX thread.
 */
fun Labeled.cutAtWidth(
    widest: String,
    vararg more: String,
    textTooltip: Boolean = true,
) {
    minWidth = 0.0
    textOverrun = OverrunStyle.ELLIPSIS
    followWidth(arrayOf(widest, *more)) { width ->
        prefWidth = width
        maxWidth = width
    }
    if (!textTooltip) return
    val full = Tooltip().also { it.textProperty().bind(textProperty()) }
    textProperty().subscribe { text ->
        tooltip = if (text.isNullOrEmpty()) null else full
    }
}

/** The width of a control whose widest text is the widest of [textWidths] and [around] it is the rest it draws. */
internal fun toolbarLabelWidth(
    textWidths: List<Double>,
    around: Double,
): Double =
    // 1 px covers the snapping of the insets to the render scale on both sides.
    ceil(textWidths.max() + around + 1.0)

private fun Labeled.followWidth(
    widest: Array<out String>,
    apply: (Double) -> Unit,
) {
    // An underscore would be measured but not drawn (JAVA_HOME).
    isMnemonicParsing = false

    // A menu button's skin draws the text in a label of its own, beside the arrow button.
    var skinLabel: Region? = null
    var arrowButton: Region? = null

    fun fix() {
        val textWidths = widest.map { Text(it).also { text -> text.font = font }.layoutBounds.width }
        val graphicWidth = graphic?.let { it.prefWidth(-1.0) + graphicTextGap } ?: 0.0
        val labelInsets = skinLabel?.let { it.insets.left + it.insets.right } ?: 0.0
        val arrowWidth = arrowButton?.prefWidth(-1.0) ?: 0.0
        apply(toolbarLabelWidth(textWidths, graphicWidth + labelInsets + arrowWidth + insets.left + insets.right))
    }
    if (this is MenuButton) {
        // Its items show the same kind of values (branches, paths).
        fun plainItems() = items.forEach { it.isMnemonicParsing = false }
        plainItems()
        items.subscribe(::plainItems)
        var skinParts = Subscription.EMPTY
        skinProperty().subscribe { skin ->
            skinParts.unsubscribe()
            val parts = (skin as? SkinBase<*>)?.children.orEmpty()
            skinLabel = parts.firstOrNull { "label" in it.styleClass } as? Region
            arrowButton = parts.firstOrNull { "arrow-button" in it.styleClass } as? Region
            // The arrow inside the arrow button is as wide as its padding, which CSS gives it after the arrow button's:
            // follow it, so the width is final before the first layout, not one layout pass late.
            val arrow = arrowButton?.childrenUnmodifiable?.firstOrNull { "arrow" in it.styleClass } as? Region
            val followed =
                listOfNotNull(
                    skinLabel?.insetsProperty(),
                    arrowButton?.insetsProperty(),
                    arrow?.insetsProperty(),
                )
            skinParts = Subscription.combine(*followed.map { it.subscribe { _: Any? -> fix() } }.toTypedArray())
            fix()
        }
    }
    // The font does not change with the padding alone (a pseudo-class keeps the style helper), so follow both.
    fontProperty().subscribe { _ -> fix() }
    insetsProperty().subscribe { _ -> fix() }
    graphicTextGapProperty().subscribe { _ -> fix() }
    // An icon's size is final only after its CSS: follow the graphic's bounds, not only its being set.
    var graphicBounds: Subscription? = null
    graphicProperty().subscribe { graphic ->
        graphicBounds?.unsubscribe()
        graphicBounds = graphic?.let { it.layoutBoundsProperty().subscribe { _ -> fix() } }
        fix()
    }
}
