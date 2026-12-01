package dev.sluide.previews.markdown

import dev.sluide.previews.TestFences
import dev.sluide.previews.TestHighlighters
import dev.sluide.previews.preview.text
import org.jsoup.Jsoup
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MermaidPreviewTest {
    private val source = "graph TD\n  A[\"<b>bold</b>\"] --> B<script>alert(1)</script>\n  %% \"quoted\" & more\n"

    @Test
    fun `the page draws the file as one diagram that shows its errors`() {
        val page = MermaidPreview.render(source, dark = false)
        val document = Jsoup.parse(page)
        val diagram = assertNotNull(document.selectFirst("pre.mermaid"))

        assertEquals(1, document.select("pre.mermaid").size)
        assertTrue(diagram.hasAttr("data-errors"))
        assertEquals(source, diagram.attr("data-source"))
        assertEquals(source, diagram.wholeText())
        assertTrue(MermaidAssets.LIBRARY.text() in page && "sluide.renderDiagrams()" in page)
        assertTrue(document.body().hasClass("mermaid-file") && document.body().hasClass("zoomable"))
        assertTrue(!document.body().hasClass("dark"))
        assertTrue(Jsoup.parse(MermaidPreview.render(source, dark = true)).body().hasClass("dark"))
    }

    @Test
    fun `the source is escaped, never markup of the page`() {
        val document = Jsoup.parse(MermaidPreview.render(source, dark = false))

        assertEquals(emptyList(), document.select("pre.mermaid b, pre.mermaid script").toList())
        // The page's own scripts only: our script, Mermaid, its page script and the call that starts it.
        assertEquals(4, document.select("script").size)
        assertTrue(document.select("script").none { "alert(1)" in it.data() })
    }

    @Test
    fun `Markdown diagrams keep hiding their errors`() {
        val markdown =
            Jsoup.parse(
                MarkdownRenderer.render(
                    "```mermaid\ngraph TD; A-->\n```\n",
                    Path("."),
                    TestHighlighters.lookup,
                    fences = TestFences.sessions(),
                ),
            )

        assertTrue(markdown.select("pre.mermaid").none { it.hasAttr("data-errors") })
    }

    @Test
    fun `the page zooms the drawing, fitted into the room below the note, a click on the diagram switching`() {
        val body = Jsoup.parse(MermaidPreview.render(source, dark = false, note = "n")).body()

        assertEquals("pre.mermaid svg", body.attr("data-zoom-target"))
        assertEquals("pre.mermaid", body.attr("data-zoom-click"))
        assertEquals("room", body.attr("data-zoom-fit"))
        assertFalse(body.hasAttr("data-zoom-parts"))
    }

    @Test
    fun `linked node ids are listed on the diagram, which has none without them`() {
        val linked = Jsoup.parse(MermaidPreview.render(source, dark = false, links = linkedSetOf("a", "b1")))
        val plain = Jsoup.parse(MermaidPreview.render(source, dark = false))

        assertEquals("a b1", linked.selectFirst("pre.mermaid")?.attr("data-node-links"))
        assertTrue(plain.select("pre.mermaid[data-node-links]").isEmpty())
    }
}
