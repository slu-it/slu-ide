package dev.sluide.editors.mermaidrendering

import javafx.stage.Stage
import org.jsoup.Jsoup
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The export's diagram drawing with the bundled Mermaid. Needs a display (`uiTest`). */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MermaidDiagramDrawerUiTest {
    @Start
    @Suppress("UNUSED_PARAMETER")
    fun start(stage: Stage) {
        // Nothing is shown: the drawer works offscreen.
    }

    private companion object {
        const val FLOWCHART = "flowchart LR\n  Start --> Middle[A longer label] --> Stop\n"
        const val SEQUENCE = "sequenceDiagram\n  Alice->>Bob: Hello Bob\n  Bob-->>Alice: Hi Alice\n"

        // Drawn once for all tests.
        val drawings by lazy { WebViewDiagramDrawer().draw(listOf(FLOWCHART, SEQUENCE, "flowchart LR\n  A -->")) }
    }

    @Test
    fun `diagrams are drawn in both themes with sizes`() {
        for (diagram in drawings.take(2)) {
            assertNull(diagram.error)
            for (svg in listOf(diagram.light, diagram.dark)) {
                val root = assertNotNull(Jsoup.parseBodyFragment(assertNotNull(svg)).selectFirst("svg"))
                val viewBox = root.attr("viewBox").split(' ').map { it.toDouble() }
                assertTrue(viewBox[2] > 0 && viewBox[3] > 0, root.attr("viewBox"))
                assertTrue(root.attr("style").contains("max-width"), root.attr("style"))
                val widths = root.select("rect[width]").map { it.attr("width").toDouble() }
                assertTrue(widths.isNotEmpty() && widths.all { it > 0 }, widths.toString())
            }
        }
        assertTrue(drawings[0].dark != drawings[0].light)
    }

    @Test
    fun `the ids of all drawings are unique in one page`() {
        val svgs = drawings.take(2).flatMap { listOf(it.light, it.dark) }.joinToString("\n")
        val ids = Jsoup.parseBodyFragment(svgs).select("[id]").map { it.id() }
        val repeated = ids.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue(repeated.isEmpty(), repeated.toString())
        // Markers too, which the arrows reference.
        assertTrue(ids.any { "arrowhead" in it || "pointEnd" in it }, ids.toString())
    }

    @Test
    fun `a diagram that does not parse gets Mermaid's error`() {
        val failed = drawings[2]
        assertFalse(failed.failed)
        assertNull(failed.light)
        assertNull(failed.dark)
        assertTrue(!failed.error.isNullOrBlank())
    }

    @Test
    fun `a diagram drawn on its own comes back drawn`() {
        // Not the shared drawings: the wiring from the page's answer to the result.
        val drawn = WebViewDiagramDrawer().draw(listOf(FLOWCHART)).single()

        assertNull(drawn.error)
        assertFalse(drawn.failed)
        assertNotNull(Jsoup.parseBodyFragment(assertNotNull(drawn.light)).selectFirst("svg"))
        assertNotNull(Jsoup.parseBodyFragment(assertNotNull(drawn.dark)).selectFirst("svg"))
    }

    @Test
    fun `what is not done in time fails with Timed out`() {
        val late = WebViewDiagramDrawer(Duration.ofMillis(1)).draw(listOf(FLOWCHART))
        val diagram = late.single()
        assertEquals("Timed out", diagram.error)
        assertTrue(diagram.failed)
        assertNull(diagram.light)
    }
}
