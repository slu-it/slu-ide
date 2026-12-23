package dev.sluide.editors.mermaid

import dev.sluide.editors.mermaidrendering.DiagramDrawer
import dev.sluide.editors.mermaidrendering.DrawnDiagram
import dev.sluide.editors.mermaidrendering.MermaidAssets
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSessions
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.text
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Mermaid fences in Markdown ([MermaidFenceRenderer]): what the page gets for the script to draw, what an export gets. */
class MermaidFencesTest {
    private fun sessions(drawer: DiagramDrawer = DiagramDrawer { emptyList() }): FenceSessions =
        FenceRenderers(listOf(MermaidFenceRenderer(drawer))).sessions({}, Runnable::run)

    /** The page of the fences with the [codes], as a page builds it: their placeholders, one every four lines. */
    private fun page(
        vararg codes: String,
        fences: FenceSessions = sessions(),
    ): Element {
        val html =
            codes.withIndex().joinToString("") { (i, code) ->
                val block = FenceBlock("mermaid", code, 2 + 4 * i, 4 + 4 * i, "Line")
                checkNotNull(fences.sessionFor(block)).placeholder(block)
            }
        return Jsoup.parseBodyFragment(html).body()
    }

    /**
     * Draws as an SVG naming its theme, or as [EVIL_SVG] if the diagram says `evil`; fails on one that says `bad`
     * (Mermaid's error) or `slow` (timed out).
     */
    private val drawer =
        DiagramDrawer { diagrams ->
            diagrams.map {
                when (it.trim()) {
                    "bad" -> DrawnDiagram(null, null, "Parse error <here>")
                    "slow" -> DrawnDiagram(null, null, "Timed out", failed = true)
                    "evil" -> DrawnDiagram(EVIL_SVG, EVIL_SVG, null)
                    else -> DrawnDiagram("<svg>light</svg>", "<svg>dark</svg>", null)
                }
            }
        }

    /** The export of the fences with the [codes]: the page after `drawAll` and the problems it reports. */
    private fun export(vararg codes: String): Pair<Element, List<String>> {
        val fences = sessions(drawer)
        val page = page(*codes, fences = fences)
        val problems = fences.drawAll(page)
        page.ownerDocument()?.outputSettings()?.prettyPrint(false)
        return page to problems
    }

    @Test
    fun `a fence is its source, as text and to draw from, with the fence's line, whatever it holds`() {
        val hostile = "graph TD; A[\"a & b\"]-->B</pre><script>alert(1)</script>\n"

        val body = page(hostile, "")

        val diagrams = body.select("pre.mermaid")
        assertEquals(listOf(hostile, ""), diagrams.map { it.attr("data-source") })
        assertEquals(listOf(hostile, ""), diagrams.map { it.wholeText() })
        assertEquals(listOf("2", "6"), diagrams.map { it.attr("data-line") })
        assertTrue(body.select("script, pre.mermaid *").isEmpty())
    }

    @Test
    fun `a page's diagrams are figures, drawn as an SVG and failed with Mermaid's error drawing`() {
        val fences = sessions()
        val page = page("graph TD; A-->B\n", "bad\n", fences = fences)

        assertEquals(emptyList(), fences.insert(page))

        val diagrams = page.select("pre.mermaid")
        assertEquals(List(2) { "pre.mermaid > svg" }, diagrams.map { it.attr("data-figure") })
        assertEquals(List(2) { "svg[aria-roledescription=error]" }, diagrams.map { it.attr("data-figure-failed") })
    }

    @Test
    fun `fences in Markdown keep hiding their errors`() {
        val body = page("graph TD; A-->\n")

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
    fun `for an export, diagrams are drawn in both variants and not left to the page's script`() {
        val (drawn, problems) = export("graph TD; A-->B\n")
        // The drawings are data in the page; as written and read again they are elements.
        val page = Jsoup.parseBodyFragment(drawn.html()).body()

        val diagram = page.select("div.diagram").single()
        assertEquals("light", diagram.selectFirst("> div.diagram-light > svg")?.text())
        assertEquals("dark", diagram.selectFirst("> div.diagram-dark > svg")?.text())
        assertFalse(diagram.hasAttr("data-line"))
        assertTrue(page.select("pre.mermaid").isEmpty())
        assertTrue(page.select("[data-figure]").isEmpty(), "an exported page has no figures to maximize")
        assertEquals(emptyList(), problems)
    }

    @Test
    fun `for an export, a diagram that cannot be drawn shows its error and is reported`() {
        val (page, problems) = export("graph TD; A-->B\n", "bad\n")

        assertEquals(1, page.select("div.diagram").size)
        assertEquals("Parse error <here>", page.select("pre.mermaid.error").single().text())
        assertTrue(page.select("pre.mermaid.failed").isEmpty())
        assertEquals(listOf("Diagram 2 could not be drawn: Parse error <here>"), problems)
    }

    @Test
    fun `for an export, a diagram that failed for another reason than its syntax is marked`() {
        val (page, problems) = export("slow\n")

        assertEquals("Timed out", page.select("pre.mermaid.error.failed").single().text())
        assertEquals(listOf("Diagram 1 could not be drawn: Timed out"), problems)
    }

    @Test
    fun `for an export, drawings are inserted as they are`() {
        val (page, _) = export("evil\n")

        assertTrue(page.html().contains("<div class=\"diagram-light\">$EVIL_SVG</div>"))
        assertEquals(2, Jsoup.parseBodyFragment(page.html()).select("div.diagram svg").size)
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

    private companion object {
        /** An SVG whose style holds escaped markup, which would become an element if it were unescaped. */
        const val EVIL_SVG = "<svg><style>a{content:\"&lt;img src=x onerror=alert(1)&gt;\"}</style></svg>"
    }
}
