package dev.sluide.editors.core.code

import dev.sluide.editors.core.StatusLineChoices
import dev.sluide.editors.core.StatusMetric
import dev.sluide.editors.core.StatusZone
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty
import javafx.event.EventHandler
import javafx.scene.Node
import javafx.scene.control.ContextMenu
import javafx.scene.input.ContextMenuEvent
import javafx.scene.layout.Region
import javafx.util.Subscription
import java.util.EnumMap

/**
 * The status line below a code view's text (ADR 0213), in three zones: on the left the caret position, then the
 * [PLACE][StatusZone.PLACE] items extensions add; on the right their [SOURCE][StatusZone.SOURCE] items, then the other
 * metrics in the order of [StatusMetric], with a faint divider between two of them. A zone shows its items in the order
 * added. A metric shows unless the user's choices hide it ([follow]); the caret position also only while [caretShown].
 *
 * When the line is narrow, the zones' items shrink first, down to their minimum widths (a label to an ellipsis), then
 * metrics drop one by one in [DROP_ORDER] ([shownMetrics]). Without metrics (before an editor's core items are
 * attached), the line shows only while it has items and takes no room otherwise. Nothing in it takes the focus. FX
 * thread.
 */
internal class StatusLine : Region() {
    private val place = mutableListOf<Node>()
    private val source = mutableListOf<Node>()
    private val metrics = EnumMap<StatusMetric, Node>(StatusMetric::class.java)

    /** Enough dividers for the metrics on the right, the unused ones hidden. */
    private val dividers = List(StatusMetric.entries.size - 2) { Region().apply { styleClass += "status-divider" } }

    /** The metrics the followed choices hide. */
    private var hidden: Set<StatusMetric> = emptySet()

    /** Whether the caret position shows (unless the choices hide it); an embedding view hides it with the text. */
    val caretShown: BooleanProperty = SimpleBooleanProperty(true).apply { addListener { _ -> requestLayout() } }

    init {
        styleClass += "code-status-bar"
        // On the line itself: an embedding view places it outside the code view, whose stylesheet does not reach it.
        stylesheets +=
            checkNotNull(
                StatusLine::class.java.getResource("/dev/sluide/editors/core/status-line.css"),
            ).toExternalForm()
        showChildren()
    }

    /** Adds [node] to [zone] after the items added before; closing the handle removes it, a second close does nothing. */
    fun add(
        node: Node,
        zone: StatusZone,
    ): AutoCloseable {
        val items = if (zone == StatusZone.PLACE) place else source
        items += node
        showChildren()
        var open = true
        return AutoCloseable {
            if (open) {
                open = false
                items -= node
                showChildren()
            }
        }
    }

    /** Shows [node] as [metric] in its place until the handle is closed; it replaces a node shown as [metric] before. */
    fun putMetric(
        metric: StatusMetric,
        node: Node,
    ): AutoCloseable {
        metrics[metric] = node
        showChildren()
        return AutoCloseable {
            if (metrics[metric] === node) {
                metrics -= metric
                showChildren()
            }
        }
    }

    /**
     * Hides the metrics [choices] hide, following their changes, and opens a menu of check items to choose them on a
     * right-click anywhere on the line; unsubscribing stops following them, which may outlive the line.
     */
    fun follow(choices: StatusLineChoices): Subscription {
        val menuItems =
            StatusLineMenuItems(choices.hidden) { metrics ->
                hidden = metrics
                requestLayout()
            }
        // Made on the first right-click: a popup needs the toolkit, the line in a unit test has none.
        var menu: ContextMenu? = null
        val request =
            EventHandler<ContextMenuEvent> { event ->
                event.consume()
                val showing = menu ?: ContextMenu(*menuItems.items.toTypedArray()).also { menu = it }
                showing.show(this, event.screenX, event.screenY)
            }
        addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, request)
        return Subscription {
            menuItems.dispose()
            removeEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, request)
            menu?.hide()
        }
    }

    /** Whether [metric] would show if there were room. */
    private fun wanted(metric: StatusMetric) = metric !in hidden && (metric != StatusMetric.CARET || caretShown.get())

    private fun showChildren() {
        children.setAll(metrics.values + place + source + dividers)
        val used = metrics.isNotEmpty() || place.isNotEmpty() || source.isNotEmpty()
        isVisible = used
        isManaged = used
    }

    private val zoneItems: List<Node> get() = (place + source).filter { it.isManaged }

    override fun computeMinWidth(height: Double) = snappedLeftInset() + snappedRightInset()

    override fun computePrefWidth(height: Double): Double {
        val items = metrics.filterKeys(::wanted).values + zoneItems
        val widths = items.sumOf { it.prefWidth(-1.0) } + STATUS_GAP * (items.size - 1).coerceAtLeast(0)
        return snappedLeftInset() + widths + snappedRightInset()
    }

    override fun computeMinHeight(width: Double) = computePrefHeight(width)

    /** As high as the highest item or metric, also of those hidden, so that hiding one does not change it. */
    override fun computePrefHeight(width: Double): Double =
        snappedTopInset() + (metrics.values + zoneItems).maxOfOrNull { it.prefHeight(-1.0) }.orZero() +
            snappedBottomInset()

    override fun layoutChildren() {
        val left = snappedLeftInset()
        val top = snappedTopInset()
        val width = getWidth() - left - snappedRightInset()
        val height = getHeight() - top - snappedBottomInset()
        val items = zoneItems
        val prefWidths = metrics.filterKeys(::wanted).mapValues { (_, node) -> node.prefWidth(-1.0) }
        val shown = shownMetrics(prefWidths, width, items.sumOf { it.minWidth(-1.0) + STATUS_GAP }, STATUS_GAP)
        metrics.forEach { (metric, node) -> node.isVisible = metric in shown }
        val metricsWidth = shown.sumOf { prefWidths.getValue(it) + STATUS_GAP }
        val room = width - metricsWidth - items.size * STATUS_GAP
        val itemWidths = items.zip(shrunkWidths(items.map { it.minWidth(-1.0) to it.prefWidth(-1.0) }, room)).toMap()

        fun put(
            node: Node,
            x: Double,
            w: Double,
        ) {
            val h = node.prefHeight(w).coerceAtMost(height)
            node.resizeRelocate(snapPositionX(x), snapPositionY(top + (height - h) / 2), snapSizeX(w), snapSizeY(h))
        }

        var x = left
        val caret = if (StatusMetric.CARET in shown) metrics.getValue(StatusMetric.CARET) else null
        for (node in listOfNotNull(caret) + place.filter { it.isManaged }) {
            val w = itemWidths[node] ?: prefWidths.getValue(StatusMetric.CARET)
            put(node, x, w)
            x += w + STATUS_GAP
        }
        var end = left + width
        val dividing = dividers.iterator()
        val rightMetrics = shown.filter { it != StatusMetric.CARET }
        for ((index, metric) in rightMetrics.asReversed().withIndex()) {
            val w = prefWidths.getValue(metric)
            if (index > 0) {
                val divider = dividing.next()
                divider.isVisible = true
                val h = height * DIVIDER_HEIGHT
                divider.resizeRelocate(
                    snapPositionX(end + STATUS_GAP / 2 - DIVIDER_WIDTH / 2),
                    snapPositionY(top + (height - h) / 2),
                    DIVIDER_WIDTH,
                    snapSizeY(h),
                )
            }
            end -= w
            put(metrics.getValue(metric), end, w)
            end -= STATUS_GAP
        }
        dividing.forEachRemaining { it.isVisible = false }
        for (node in source.filter { it.isManaged }.asReversed()) {
            val w = itemWidths.getValue(node)
            end -= w
            put(node, end, w)
            end -= STATUS_GAP
        }
    }
}

private fun Double?.orZero() = this ?: 0.0

/** A divider's width and its share of the line's height. */
private const val DIVIDER_WIDTH = 1.0
private const val DIVIDER_HEIGHT = 0.6

/** The gap between two items of the status line, with a divider in its middle between two metrics. */
internal const val STATUS_GAP = 12.0

/** The order in which metrics drop from a narrow status line: the caret position last. */
internal val DROP_ORDER =
    listOf(
        StatusMetric.LINE_ENDINGS,
        StatusMetric.ENCODING,
        StatusMetric.LINES,
        StatusMetric.SIZE,
        StatusMetric.CHARACTERS,
        StatusMetric.WORDS,
        StatusMetric.CARET,
    )

/**
 * The metrics of [widths] (their preferred widths) that fit into [available] beside the zones' items at their minimum
 * widths ([zonesMinWidth], with a [gap] after each), dropping metrics in [DROP_ORDER] until the rest fits; each shown
 * metric takes its width and a [gap].
 */
internal fun shownMetrics(
    widths: Map<StatusMetric, Double>,
    available: Double,
    zonesMinWidth: Double,
    gap: Double,
): Set<StatusMetric> {
    val shown = LinkedHashSet(widths.keys)
    for (metric in DROP_ORDER) {
        if (zonesMinWidth + shown.sumOf { widths.getValue(it) + gap } <= available) break
        shown -= metric
    }
    return shown
}

/**
 * The widths of items with the minimum and preferred widths [sizes] in [room]: their preferred widths if they fit, else
 * each shrinks from its preferred towards its minimum width in proportion to how far it can, never below its minimum.
 */
internal fun shrunkWidths(
    sizes: List<Pair<Double, Double>>,
    room: Double,
): List<Double> {
    val preferred = sizes.sumOf { it.second }
    if (preferred <= room) return sizes.map { it.second }
    val minimum = sizes.sumOf { it.first }
    val share = ((room - minimum) / (preferred - minimum)).coerceIn(0.0, 1.0)
    return sizes.map { (min, pref) -> min + (pref - min) * share }
}
