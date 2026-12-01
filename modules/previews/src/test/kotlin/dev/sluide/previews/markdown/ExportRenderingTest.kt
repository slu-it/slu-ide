package dev.sluide.previews.markdown

import dev.sluide.previews.preview.PreviewPage
import dev.sluide.previews.preview.text
import org.jsoup.Jsoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ExportRenderingTest {
    private val first = DrawnDiagram("<svg/>", "<svg/>", null)

    @Test
    fun `what came in is kept and what is missing failed`() {
        val rendering = exportRendering(2, 3, listOf("<b>x</b>", null), listOf(first), "Timed out")
        assertEquals(listOf("<b>x</b>", null), rendering.math)
        assertSame(first, rendering.diagrams[0])
        assertFalse(rendering.diagrams[0].failed)
        for (missing in rendering.diagrams.drop(1)) {
            assertEquals("Timed out", missing.error)
            assertTrue(missing.failed)
        }
    }

    @Test
    fun `formulas that did not come in are not typeset`() {
        assertEquals(listOf(null, null), exportRendering(2, 0, null, emptyList(), "Timed out").math)
    }

    @Test
    fun `everything came in`() {
        val rendering = exportRendering(1, 1, listOf("<b>x</b>"), listOf(first), null)
        assertEquals(listOf("<b>x</b>"), rendering.math)
        assertEquals(listOf(first), rendering.diagrams)
    }

    @Test
    fun `the export's drawing page has the previews' stylesheet, in whose font Mermaid measures text`() {
        // Checked once in the WebView: a sequence diagram is drawn 3 px narrower without it.
        val page = Jsoup.parse(WebViewExportRenderer.page(math = false, diagrams = true))

        assertEquals(listOf(PreviewPage.STYLESHEET.text().trim()), page.select("style").map { it.data().trim() })
    }

    @Test
    fun `the export's page loads KaTeX only for math and Mermaid only for diagrams`() {
        // By name: a failure would print the libraries whole.
        fun names(libraries: List<String>) =
            libraries.map {
                if (it == MathAssets.KATEX.text()) {
                    "KaTeX"
                } else if (it == MermaidAssets.LIBRARY.text()) {
                    "Mermaid"
                } else {
                    "?"
                }
            }

        assertEquals(listOf("KaTeX"), names(exportLibraries(math = true, diagrams = false)))
        assertEquals(listOf("Mermaid"), names(exportLibraries(math = false, diagrams = true)))
        assertEquals(listOf("KaTeX", "Mermaid"), names(exportLibraries(math = true, diagrams = true)))
    }
}
