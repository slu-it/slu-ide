package dev.sluide.editors.bicep

import dev.sluide.editors.mermaidrendering.MermaidAssets
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.text
import org.jsoup.Jsoup
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BicepPreviewTest {
    @Test
    fun `the page draws the resource graph like a Mermaid file, after the source`() {
        val page = Jsoup.parse(BicepPreview.render(MAIN_BICEP, dark = true))
        val diagram = assertNotNull(page.selectFirst("pre.mermaid"))

        assertEquals(BicepResourceGraph.of(MAIN_BICEP).mermaid, diagram.attr("data-source"))
        assertTrue(diagram.hasAttr("data-errors"))
        assertTrue(page.body().hasClass("dark") && page.body().hasClass("mermaid-file"))
        assertNull(page.selectFirst(".diagram-note"))
        assertEquals(PreviewMode.SOURCE, BicepPreview.defaultMode)
    }

    @Test
    fun `a file without resources or modules says so, without Mermaid`() {
        val page = Jsoup.parse(BicepPreview.render("param p string\n// resource x 'A' = {}\n", dark = false))

        assertNull(page.selectFirst("pre.mermaid"))
        assertEquals("No resources or modules in this file.", page.selectFirst("p.diagram-note")?.text())
        assertTrue(
            page.select("script").none { MermaidAssets.LIBRARY.text() in it.data() },
            "no Mermaid without a diagram",
        )
    }

    @Test
    fun `a graph that is cut says so above the diagram`() {
        val many = (0 until 201).joinToString("\n") { "resource r$it 'A' = {}" }
        val page = Jsoup.parse(BicepPreview.render(many, dark = false))

        assertEquals("Showing the first 200 of 201 resources and modules.", page.selectFirst("p.diagram-note")?.text())
        assertEquals(1, page.select("pre.mermaid").size)
    }

    @Test
    fun `builds the page of render with one frame for every graph, as a swap preview`() {
        val file = Path.of("main.bicep")
        val built = BicepPreview.build(MAIN_BICEP, file, true, file, null)

        assertEquals(LiveUpdate.SWAP, BicepPreview.liveUpdate)
        assertEquals(BicepPreview.render(MAIN_BICEP, dark = true), built.html)
        assertEquals(BicepPreview.build("resource r 'A' = {}", file, false, file, null).frame, built.frame)
        assertNull(built.problem)
        assertEquals(
            BicepResourceGraph.of(MAIN_BICEP).mermaid,
            Jsoup.parseBodyFragment(built.body).selectFirst("pre.mermaid")?.attr("data-source"),
        )
    }

    @Test
    fun `a swap costs by the graph Mermaid draws, not the Bicep characters`() {
        assertEquals(55.0 + 10.0 * 20, BicepPreview.liveCost.millis(20_000))
    }

    @Test
    fun `a graph that cannot be read is a problem with the note as its page, a file without resources is none`() {
        val failed = BicepPreview.built("x", dark = false) { error("boom") }

        assertEquals("The resource graph could not be read: boom", failed.problem)
        assertTrue("The resource graph could not be read: boom" in failed.html)
        assertNull(BicepPreview.built("param p string", dark = false).problem)
        assertNull(BicepPreview.built(MAIN_BICEP, dark = false).problem)
    }
}
