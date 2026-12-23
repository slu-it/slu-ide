package dev.sluide.editors.preview

import dev.sluide.editors.preview.FigureState.DRAWN
import dev.sluide.editors.preview.FigureState.FAILED
import dev.sluide.editors.preview.FigureState.HIDDEN
import dev.sluide.editors.preview.FigureState.PENDING
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the maximized view decides about the figures of its document: where to step to, and what a change means. */
internal class FigureLinkTest {
    /** Figures of the [states], their ids `a`, `b`, … */
    private fun figures(vararg states: FigureState) = states.mapIndexed { i, state -> PageFigure("${'a' + i}", state) }

    private fun steps(
        index: Int,
        vararg states: FigureState,
    ) = FigureSteps(figures(*states), index)

    @Test
    fun `previous and next go to the nearest drawn figures`() {
        val steps = steps(2, DRAWN, PENDING, DRAWN, FAILED, HIDDEN, DRAWN)
        assertEquals(2 to 3, steps.number to steps.count)
        assertEquals(0, steps.target(-1))
        assertEquals(5, steps.target(1))
    }

    @Test
    fun `the ends are the ends`() {
        val first = steps(0, DRAWN, DRAWN)
        assertEquals(1 to 2, first.number to first.count)
        assertNull(first.target(-1))
        assertEquals(1, first.target(1))
        val last = steps(1, DRAWN, DRAWN)
        assertEquals(2 to 2, last.number to last.count)
        assertNull(last.target(1))
    }

    @ParameterizedTest
    @EnumSource(FigureState::class)
    fun `the current figure counts whatever its state`(state: FigureState) {
        val steps = steps(1, DRAWN, state, DRAWN)
        assertEquals(2 to 3, steps.number to steps.count)
        assertEquals(0 to 2, steps.target(-1) to steps.target(1))
    }

    @Test
    fun `a single figure, or the only drawn one, has nowhere to go`() {
        for (steps in listOf(steps(0, DRAWN), steps(1, FAILED, DRAWN, HIDDEN))) {
            assertEquals(1 to 1, steps.number to steps.count)
            assertNull(steps.target(-1))
            assertNull(steps.target(1))
        }
    }

    @ParameterizedTest
    @CsvSource("PENDING, false", "HIDDEN, false", "FAILED, true")
    fun `a figure that is not drawn keeps what shows, and only a failed one says so`(
        state: FigureState,
        failed: Boolean,
    ) {
        val new = listOf(PageFigure("new", DRAWN), PageFigure("a", state))
        assertEquals(FigureChange.Kept(1, failed), followed(figures(DRAWN), 0, new))
    }

    @Test
    fun `a drawn figure is shown where it is now`() {
        val new = listOf(PageFigure("new", DRAWN), PageFigure("a", DRAWN))
        assertEquals(FigureChange.Drawn(1), followed(figures(DRAWN), 0, new))
    }

    @Test
    fun `a figure that is not in the document any more is gone`() {
        assertEquals(FigureChange.Gone, followed(figures(DRAWN, DRAWN), 1, figures(DRAWN)))
        assertEquals(FigureChange.Gone, followed(figures(DRAWN), 0, emptyList()))
    }

    @Test
    fun `contents are the same if html, kind and colours are`() {
        fun content(
            html: String = "<img>",
            kind: FigureKind = FigureKind.BITMAP,
            dark: Boolean = false,
        ) = FigureContent(html, kind, dark)
        assertTrue(content().sameAs(content()))
        assertFalse(content().sameAs(content(html = "<img >")))
        assertFalse(content().sameAs(content(kind = FigureKind.SVG_IMAGE)))
        assertFalse(content().sameAs(content(dark = true)))
        assertFalse(content(dark = true).sameAs(content()))
        assertFalse(content().sameAs(null))
    }
}
