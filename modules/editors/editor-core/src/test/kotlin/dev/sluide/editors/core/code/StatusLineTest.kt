package dev.sluide.editors.core.code

import dev.sluide.editors.core.StatusLineChoices
import dev.sluide.editors.core.StatusMetric
import dev.sluide.editors.core.StatusMetric.CARET
import dev.sluide.editors.core.StatusMetric.CHARACTERS
import dev.sluide.editors.core.StatusMetric.ENCODING
import dev.sluide.editors.core.StatusMetric.LINES
import dev.sluide.editors.core.StatusMetric.LINE_ENDINGS
import dev.sluide.editors.core.StatusMetric.SIZE
import dev.sluide.editors.core.StatusMetric.WORDS
import dev.sluide.editors.core.StatusZone
import javafx.collections.FXCollections
import javafx.collections.ObservableSet
import javafx.geometry.Insets
import javafx.scene.Node
import javafx.scene.layout.Region
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The layout of the status line ([StatusLine]) with plain regions as items, and which metrics fit ([shownMetrics],
 * [shrunkWidths]); no display: plain regions need no skin. Its core items in a code view are `StatusLineUiTest`'s.
 */
class StatusLineTest {
    private val gap = STATUS_GAP

    private fun item(
        width: Double,
        min: Double = width,
    ) = Region().apply {
        setPrefSize(width, 10.0)
        minWidth = min
    }

    /**
     * Lays the line out at [width]: a new width asks for a layout, a change at the same width must ask itself. Twice:
     * the first pass hides the unused dividers, which asks for another.
     */
    private fun StatusLine.laidOut(width: Double) =
        apply {
            resize(width, 20.0)
            layout()
            layout()
        }

    private val Node.x get() = layoutX
    private val Node.right get() = layoutX + layoutBounds.width

    /** The shown dividers' bounds in the line, from left to right. */
    private fun StatusLine.dividerBounds() =
        childrenUnmodifiable
            .filter { "status-divider" in it.styleClass && it.isVisible }
            .map { it.boundsInParent }
            .sortedBy { it.minX }

    private class Choices : StatusLineChoices {
        override val hidden: ObservableSet<StatusMetric> = FXCollections.observableSet()
    }

    @Test
    fun `zone items show in the order added, place items left and source items right, closing twice is harmless`() {
        val line = StatusLine()
        assertFalse(line.isVisible || line.isManaged, "no items, no metrics: no room taken")
        val first = item(40.0)
        val second = item(30.0)
        val source = item(50.0)
        val last = item(20.0)

        val one = line.add(first, StatusZone.PLACE)
        line.add(source, StatusZone.SOURCE)
        line.add(second, StatusZone.PLACE)
        val four = line.add(last, StatusZone.SOURCE)
        line.laidOut(600.0)

        assertTrue(line.isVisible && line.isManaged)
        assertEquals(listOf(0.0, 40 + gap), listOf(first.x, second.x))
        assertEquals(listOf(600 - 20 - gap - 50, 600.0 - 20), listOf(source.x, last.x))
        one.close()
        one.close()
        four.close()
        line.laidOut(600.0)
        assertEquals(0.0, second.x, "the second place item moves to the start")
        assertEquals(600.0, source.right, "the other source item to the end")
        assertTrue(first.parent == null && last.parent == null)
        line.add(item(10.0), StatusZone.PLACE).close()
        assertTrue(line.isVisible, "items left")

        // As a source item that keeps its place last does: close its handle, add the same node again.
        line.add(first, StatusZone.PLACE)
        one.close()
        assertSame(line, first.parent, "an old handle's second close leaves the node a new handle shows")
    }

    @Test
    fun `the line shows only while it has items or metrics, with its own style class and stylesheet`() {
        val line = StatusLine()
        assertTrue("code-status-bar" in line.styleClass)
        assertTrue(line.stylesheets.single().endsWith("/dev/sluide/editors/core/status-line.css"))

        val lines = item(10.0)
        val metric = line.putMetric(LINES, lines)
        assertTrue(line.isVisible && line.isManaged, "a metric")
        val place = line.add(item(10.0), StatusZone.PLACE)
        metric.close()
        assertEquals(null, lines.parent, "the metric goes at once")
        assertTrue(line.isVisible && line.isManaged, "a place item")
        val source = line.add(item(10.0), StatusZone.SOURCE)
        place.close()
        assertTrue(line.isVisible && line.isManaged, "a source item")
        source.close()
        assertFalse(line.isVisible || line.isManaged)
    }

    @Test
    fun `the caret goes left before the place items, the other metrics right after the source items with dividers`() {
        val line = StatusLine().apply { padding = Insets(2.0, 6.0, 4.0, 5.0) }
        val caret = item(60.0)
        val chars = item(70.0)
        val lines = item(50.0)
        val place = item(30.0)
        val source = item(40.0)
        line.putMetric(LINES, lines)
        line.add(source, StatusZone.SOURCE)
        line.putMetric(CHARACTERS, chars)
        line.add(place, StatusZone.PLACE)
        line.putMetric(CARET, caret)
        val tall = item(20.0).apply { prefHeight = 30.0 }
        line.add(tall, StatusZone.PLACE)

        line.laidOut(800.0)

        assertEquals(listOf(5.0, 5 + 60 + gap, 5 + 90 + 2 * gap), listOf(caret.x, place.x, tall.x), "after the inset")
        assertEquals(listOf(794 - 50.0, 794 - 50 - gap - 70), listOf(lines.x, chars.x), "lines after characters")
        assertEquals(listOf(50.0, 70.0), listOf(lines.width, chars.width))
        assertEquals(chars.x - gap - 40, source.x)
        assertEquals(listOf(4.0, 10.0), listOf(caret.layoutY, caret.height), "centred in the 14 px between the insets")
        assertEquals(listOf(2.0, 14.0), listOf(tall.layoutY, tall.height), "a higher item fills them")
        val divider = line.dividerBounds().single()
        assertEquals(lines.x - gap / 2, divider.centerX, 1.0, "one divider, in the middle between the metrics")
        assertEquals(1.0, divider.width)
        assertEquals(2 + 14 * 0.2, divider.minY, 1.0)
        assertEquals(14 * 0.6, divider.height, 1.0)
    }

    @Test
    fun `every metric shows with a divider between two on the right, a new neighbour brings one`() {
        val line = StatusLine()
        val metrics = StatusMetric.entries.associateWith { item(40.0) }
        line.putMetric(LINES, metrics.getValue(LINES))
        line.laidOut(800.0)
        assertTrue(line.dividerBounds().isEmpty(), "one metric on the right")

        metrics.forEach(line::putMetric)
        line.laidOut(800.0)

        assertTrue(metrics.values.all { it.isVisible })
        assertEquals(0.0, metrics.getValue(CARET).x)
        val right = StatusMetric.entries.drop(1).map { metrics.getValue(it).x }
        assertEquals((0 until 6).map { 800 - 40 - (5 - it) * (40 + gap) }, right, "in their order, at the end")
        val dividers = line.dividerBounds()
        assertEquals(5, dividers.size)
        right.drop(1).zip(dividers).forEach { (x, divider) -> assertEquals(x - gap / 2, divider.centerX, 1.0) }
    }

    @Test
    fun `a metric put again replaces the one before, closing the replaced one's handle keeps the new one`() {
        val line = StatusLine()
        val old = item(10.0)
        val new = item(20.0)
        val first = line.putMetric(LINES, old)
        line.putMetric(LINES, new)

        first.close()
        line.laidOut(300.0)

        assertEquals(null, old.parent)
        assertEquals(300.0, new.right)
    }

    @Test
    fun `a narrow line shrinks the zone items first, then drops metrics, a wide one brings them back`() {
        val line = StatusLine()
        val place = item(200.0, min = 20.0)
        val source = item(100.0, min = 40.0)
        line.add(place, StatusZone.PLACE)
        line.add(source, StatusZone.SOURCE)
        val metrics = listOf(CARET, CHARACTERS, LINES).associateWith { item(50.0) }
        metrics.forEach(line::putMetric)

        line.laidOut(3 * (50 + gap) + 20 + gap + 40 + gap)
        assertTrue(metrics.values.all { it.isVisible }, "all metrics, the items at their minimum widths")
        assertEquals(listOf(20.0, 40.0), listOf(place.width, source.width))

        line.laidOut(3 * (50 + gap) + 20 + gap + 40 + gap - 1)
        assertFalse(metrics.getValue(LINES).isVisible, "lines drop first")
        assertTrue(metrics.getValue(CARET).isVisible && metrics.getValue(CHARACTERS).isVisible)
        assertEquals(metrics.getValue(CHARACTERS).x - gap, source.right, 2.0, "the source item right before characters")

        line.laidOut(20 + gap + 40 + gap + 50 + gap - 1)
        assertFalse(metrics.getValue(CARET).isVisible, "the caret last")
        assertEquals(0.0, place.x, "the place items go where the caret was")

        line.laidOut(1000.0)
        assertTrue(metrics.values.all { it.isVisible })
        assertEquals(listOf(200.0, 100.0), listOf(place.width, source.width))
    }

    @Test
    fun `the metrics the choices hide take no room, live, until unsubscribed`() {
        val line = StatusLine()
        val chars = item(70.0)
        val lines = item(50.0)
        line.putMetric(CHARACTERS, chars)
        line.putMetric(LINES, lines)
        val choices = Choices().apply { hidden += LINE_ENDINGS }

        val following = line.follow(choices)
        line.laidOut(400.0)
        assertTrue(lines.isVisible)
        choices.hidden += LINES
        line.layout()

        assertFalse(lines.isVisible)
        assertEquals(400.0, chars.right, "characters at the end")
        assertTrue(line.dividerBounds().isEmpty())
        choices.hidden -= LINES
        line.layout()
        assertTrue(lines.isVisible)
        assertEquals(400.0, lines.right)

        following.unsubscribe()
        choices.hidden += LINES
        line.laidOut(401.0)
        assertTrue(lines.isVisible, "not followed any more")
    }

    @Test
    fun `the caret position shows only while shown and not hidden by the choices`() {
        val line = StatusLine()
        val caret = item(60.0)
        val place = item(30.0)
        val lines = item(50.0)
        line.putMetric(CARET, caret)
        line.putMetric(LINES, lines)
        line.add(place, StatusZone.PLACE)
        val choices = Choices()
        line.follow(choices)
        line.laidOut(400.0)
        assertTrue(caret.isVisible)

        line.caretShown.set(false)
        line.layout()
        assertFalse(caret.isVisible)
        assertEquals(0.0, place.x)
        assertTrue(lines.isVisible, "the other metrics stay")

        line.caretShown.set(true)
        choices.hidden += CARET
        line.laidOut(400.0)
        assertFalse(caret.isVisible)

        choices.hidden -= CARET
        line.laidOut(400.0)
        assertTrue(caret.isVisible)
        assertEquals(60 + gap, place.x)
    }

    @Test
    fun `the line wants its shown items side by side, needs no width, and is as high as its highest item`() {
        val line = StatusLine().apply { padding = Insets(2.0, 6.0, 3.0, 5.0) }
        line.putMetric(CHARACTERS, item(30.0).apply { prefHeight = 25.0 })
        line.putMetric(LINES, item(40.0))
        line.add(item(50.0), StatusZone.PLACE)
        val unmanaged = item(70.0).apply { prefHeight = 40.0 }.apply { isManaged = false }
        line.add(unmanaged, StatusZone.SOURCE)
        line.follow(Choices().apply { hidden += CHARACTERS })

        assertEquals(5 + 40 + gap + 50 + 6, line.prefWidth(-1.0), "the hidden metric and the unmanaged item left out")
        assertEquals(11.0, line.minWidth(-1.0), "the insets only: metrics drop instead")
        assertEquals(2 + 25 + 3.0, line.prefHeight(-1.0), "the hidden metric counts, so hiding it keeps the height")
        assertEquals(line.prefHeight(-1.0), line.minHeight(-1.0))
        val placeHigher = StatusLine().apply { padding = Insets(2.0, 6.0, 3.0, 5.0) }
        placeHigher.putMetric(LINES, item(40.0))
        placeHigher.add(item(50.0).apply { prefHeight = 30.0 }, StatusZone.PLACE)
        assertEquals(2 + 30 + 3.0, placeHigher.prefHeight(-1.0), "a higher item after the metrics")
        assertEquals(11.0, StatusLine().apply { padding = Insets(2.0, 6.0, 3.0, 5.0) }.prefWidth(-1.0), "empty")
        assertEquals(5.0, StatusLine().apply { padding = Insets(2.0, 6.0, 3.0, 5.0) }.prefHeight(-1.0), "empty")
    }

    @ParameterizedTest
    @ValueSource(ints = [7, 6, 5, 4, 3, 2, 1, 0])
    fun `metrics drop one by one in their order, the caret last`(fitting: Int) {
        val widths = StatusMetric.entries.associateWith { 50.0 }

        val shown = shownMetrics(widths, fitting * 60.0, 0.0, 10.0)

        assertEquals(DROP_ORDER.drop(7 - fitting).toSet(), shown)
        assertEquals(DROP_ORDER.drop(8 - fitting).toSet(), shownMetrics(widths, fitting * 60.0 - 0.5, 0.0, 10.0))
    }

    @Test
    fun `the zones' minimum widths count, metrics that are not there do not`() {
        val widths = mapOf(CARET to 60.0, WORDS to 40.0, CHARACTERS to 80.0, LINES to 50.0, SIZE to 30.0)

        assertEquals(widths.keys, shownMetrics(widths, 100.0 + 260 + 5 * 10, 100.0, 10.0))
        assertEquals(setOf(CARET, WORDS, CHARACTERS, SIZE), shownMetrics(widths, 409.0, 100.0, 10.0), "lines first")
        assertEquals(setOf(CARET, WORDS, CHARACTERS), shownMetrics(widths, 349.0, 100.0, 10.0))
        assertEquals(setOf(CARET), shownMetrics(widths, 100.0 + 70, 100.0, 10.0))
        assertEquals(emptySet(), shownMetrics(widths, 169.0, 100.0, 10.0))
        assertEquals(setOf(ENCODING), shownMetrics(mapOf(ENCODING to 20.0), 30.0, 0.0, 10.0))
    }

    @Test
    fun `zone items keep their preferred widths while they fit, else shrink in proportion, not below the minimum`() {
        val sizes = listOf(0.0 to 100.0, 20.0 to 60.0, 30.0 to 30.0)

        assertEquals(listOf(100.0, 60.0, 30.0), shrunkWidths(sizes, 190.0))
        assertEquals(listOf(100.0, 60.0, 30.0), shrunkWidths(sizes, 500.0))
        assertEquals(listOf(50.0, 40.0, 30.0), shrunkWidths(sizes, 120.0))
        assertEquals(listOf(0.0, 20.0, 30.0), shrunkWidths(sizes, 50.0))
        assertEquals(listOf(0.0, 20.0, 30.0), shrunkWidths(sizes, 10.0))
        assertEquals(emptyList(), shrunkWidths(emptyList(), 10.0))
        assertEquals(listOf(10.0, 20.0), shrunkWidths(listOf(10.0 to 10.0, 20.0 to 20.0), 30.0), "fixed, just fitting")
    }
}
