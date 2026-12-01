package dev.sluide.previews.markdown

import dev.sluide.editors.mermaidrendering.DrawnDiagram
import dev.sluide.editors.mermaidrendering.MermaidAssets
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.text
import dev.sluide.previews.TestFences
import dev.sluide.previews.TestHighlighters
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Mermaid fences in Markdown ([MermaidFenceRenderer]): what the page gets for the script to draw. */
class MermaidFencesTest {
    @TempDir
    lateinit var dir: Path

    private fun body(markdown: String) =
        MarkdownRenderer.body(markdown, dir, TestHighlighters.lookup, fences = TestFences.sessions())

    @Test
    fun `a fence is its source, as text and to draw from, with the fence's line, whatever it holds`() {
        val hostile = "graph TD; A[\"a & b\"]-->B</pre><script>alert(1)</script>\n"

        val body = body("Intro\n\n```mermaid\n$hostile```\n\n```mermaid\n```\n")

        val diagrams = body.select("pre.mermaid")
        assertEquals(listOf(hostile, ""), diagrams.map { it.attr("data-source") })
        assertEquals(listOf(hostile, ""), diagrams.map { it.wholeText() })
        assertEquals(listOf("2", "6"), diagrams.map { it.attr("data-line") })
        assertTrue(body.select("script, pre.mermaid *").isEmpty())
    }

    @Test
    fun `fences in Markdown keep hiding their errors`() {
        val body = body("```mermaid\ngraph TD; A-->\n```\n")

        assertTrue(body.select("pre.mermaid").none { it.hasAttr("data-errors") })
    }

    @Test
    fun `the renderer draws mermaid fences, its pages load Mermaid's stylesheet, Mermaid and its page script`() {
        val renderer = MermaidFenceRenderer()
        assertEquals(setOf("mermaid"), renderer.languages)
        val assets = renderer.session({}, Runnable::run).assets()

        assertEquals(
            listOf(
                PageAsset("/dev/sluide/editors/mermaidrendering/mermaid.css", PageAsset.Kind.STYLE),
                PageAsset("/dev/sluide/editors/mermaidrendering/vendor/mermaid/mermaid.min.js", PageAsset.Kind.SCRIPT),
                PageAsset(
                    "/dev/sluide/editors/mermaidrendering/mermaid.js",
                    PageAsset.Kind.SCRIPT,
                    "sluide.renderDiagrams();",
                ),
            ),
            assets,
        )
        assertEquals(MermaidAssets.all, assets)
        for (asset in assets) assertNotNull(javaClass.getResource(asset.resource), asset.resource)
        assertTrue("renderDiagrams" in MermaidAssets.SCRIPT.text() && "pre.mermaid" in MermaidAssets.STYLE.text())
    }

    @Test
    fun `for an export, a diagram without both variants shows that it was not drawn and is reported`() {
        // Each diagram comes in on its own from the drawing page (`sluideOffscreen.emit`), with either variant missing.
        val drawn =
            listOf(
                DrawnDiagram("<svg>l</svg>", null, null),
                DrawnDiagram(null, "<svg>d</svg>", null),
                DrawnDiagram(null, null, null),
            )
        val session = MermaidFenceRenderer { drawn }.session({}, Runnable::run)
        val sources = listOf("a", "b", "c")
        val page =
            Jsoup
                .parseBodyFragment(sources.joinToString("") { "<pre class=\"mermaid\" data-source=\"$it\">$it</pre>" })
                .body()

        val problems = session.drawAll(page)

        assertEquals(listOf("Not drawn", "Not drawn", "Not drawn"), page.select("pre.mermaid.error").map { it.text() })
        assertTrue(page.select("div.diagram, svg").isEmpty())
        assertEquals((1..3).map { "Diagram $it could not be drawn: Not drawn" }, problems)
    }
}
