package dev.sluide.ide.editors

import dev.sluide.editors.mermaidrendering.MermaidAssets
import dev.sluide.editors.notebook.testNotebookPage
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.MarkdownSession
import dev.sluide.editors.preview.text
import dev.sluide.ide.TestHighlighters
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Notebooks with the real Markdown preview and its fences (the notebook module's own tests use a fake Markdown, it has
 * no Markdown engine): here `ide` has every module.
 */
class NotebookMarkdownTest {
    @TempDir
    lateinit var dir: Path

    private fun session(fake: FakeFenceRenderer? = null): MarkdownSession =
        TestFences
            .rendering(fake?.registry() ?: TestFences.registry)
            .session({}, Runnable::run)

    private fun page(
        json: String,
        session: MarkdownSession = session(),
    ) = testNotebookPage(json, dir, TestHighlighters.registry, session)

    @Test
    fun `a markdown cell between thematic breaks is not front matter`() {
        val page =
            Jsoup.parse(page("""{"cells":[{"cell_type":"markdown","source":["---\n","### Exercise 1\n","---"]}]}"""))

        assertEquals(2, page.select(".cell.markdown hr").size)
        assertEquals("Exercise 1", page.selectFirst(".cell.markdown h3")?.text())
        assertTrue(page.select("pre.front-matter").isEmpty())
    }

    @Test
    fun `markdown cells are rendered with math and attached images`() {
        val json =
            """{"cells":[{"cell_type":"markdown","source":["# Analysis\n", "Energy ${'$'}E=mc^2${'$'} ![chart](attachment:c.png)"],
             "attachments": {"c.png": {"image/png": "iVBORw0K\nGgo="}}}]}"""

        val page = Jsoup.parse(page(json))

        assertEquals("Analysis", page.selectFirst(".cell.markdown h1")?.text())
        assertEquals("E=mc^2", page.selectFirst(".cell.markdown .math")?.text())
        assertEquals("data:image/png;base64,iVBORw0KGgo=", page.selectFirst(".cell.markdown img")?.attr("src"))
    }

    @Test
    fun `Markdown outputs are rendered and sanitised`() {
        val json =
            """{"cells":[{"cell_type":"code","source":"x","outputs":[{"output_type":"display_data",
              "data":{"text/markdown":"**bold** <script>alert(1)</script>","text/plain":"<Markdown>"}}]}]}"""

        val output = assertNotNull(Jsoup.parse(page(json)).selectFirst(".output"))

        assertEquals("bold", output.selectFirst("strong")?.text())
        assertNull(output.selectFirst("script"))
    }

    @Test
    fun `Mermaid fences in Markdown cells and in Markdown outputs are left to the page's script`() {
        val notebook =
            """{"cells":[{"cell_type":"markdown","source":"```mermaid\ngraph TD; A-->B\n```\n"},""" +
                """{"cell_type":"code","source":"x","outputs":[{"output_type":"display_data",""" +
                """"data":{"text/markdown":"```mermaid\ngraph TD; C-->D\n```\n"}}]}]}"""

        val html = page(notebook)

        assertEquals(
            listOf("graph TD; A-->B\n", "graph TD; C-->D\n"),
            Jsoup.parse(html).select("pre.mermaid").map { it.attr("data-source") },
        )
        assertTrue(MermaidAssets.LIBRARY.text() in html && "sluide.renderDiagrams()" in html, "the page loads Mermaid")
        val code = """{"cells":[{"cell_type":"markdown","source":"```kotlin\nval x = 1\n```\n"}]}"""
        assertFalse(MermaidAssets.LIBRARY.text() in page(code), "only a page with a diagram")
        val broken =
            """{"cells":[{"cell_type":"markdown","source":"```mermaid\nA\n```"},{"cell_type":"code","source":[{}]}]}"""
        assertFalse(MermaidAssets.LIBRARY.text() in page(broken), "none on an error page")
    }

    @Test
    fun `fences of Markdown cells reach the renderer's session in the cell's lines, named after the cell`() {
        val fake = FakeFenceRenderer()
        val notebook =
            """{"cells":[{"cell_type":"code","source":"x","outputs":[]},""" +
                """{"cell_type":"markdown","source":"Intro\n\n```fake\nA\n```\n"}]}"""

        val page = Jsoup.parse(page(notebook, session(fake)))

        assertEquals(listOf(FenceBlock("fake", "A\n", 2, 4, "Cell 2, line")), fake.sessions.single().blocks)
        assertEquals(listOf("drawn A"), page.select(".cell.markdown p.drawn").map { it.text() })
    }

    @Test
    fun `fences of Markdown outputs reach the session in the output's lines, named after the cell's output`() {
        val fake = FakeFenceRenderer()
        val notebook =
            """{"cells":[{"cell_type":"markdown","source":"Intro"},""" +
                """{"cell_type":"code","source":"x","outputs":[{"output_type":"display_data",""" +
                """"data":{"text/markdown":"```fake\nB\n```\n"}}]}]}"""

        val page = Jsoup.parse(page(notebook, session(fake)))

        assertEquals(listOf(FenceBlock("fake", "B\n", 0, 2, "Cell 2 output, line")), fake.sessions.single().blocks)
        assertEquals(listOf("drawn B"), page.select(".cell.code .output p.drawn").map { it.text() })
    }

    @Test
    fun `fences of several Markdown cells share one session and one insert`() {
        val fake = FakeFenceRenderer()
        val notebook =
            """{"cells":[{"cell_type":"code","source":"x","outputs":[]},""" +
                """{"cell_type":"markdown","source":"Intro\n\n```fake\nA\n```\n"},""" +
                """{"cell_type":"markdown","source":"```fake\nB\n```\n"}]}"""
        val page = Jsoup.parse(page(notebook, session(fake)))

        val fences = fake.sessions.single()
        assertEquals(
            listOf(FenceBlock("fake", "A\n", 2, 4, "Cell 2, line"), FenceBlock("fake", "B\n", 0, 2, "Cell 3, line")),
            fences.blocks,
        )
        assertEquals(1, fences.inserted.size, "one insert for the whole page")
        assertEquals(listOf("drawn A", "drawn B"), page.select(".cell.markdown p.drawn").map { it.text() })
    }

    @Test
    fun `attachments with encoded names, in Markdown and in raw HTML`() {
        val json =
            """{"cells":[{"cell_type":"markdown","source":"![a](attachment:my%20plot.png) <img src=\"attachment:b.png\">",
            "attachments":{"my plot.png":{"image/png":"AQ=="},"b.png":{"image/png":"Ag=="}}}]}"""

        assertEquals(
            listOf("data:image/png;base64,AQ==", "data:image/png;base64,Ag=="),
            Jsoup.parse(page(json)).select("img").map { it.attr("src") },
        )
    }

    @Test
    fun `the sanitiser drops the unknown tags of a Markdown cell and keeps their text`() {
        val json =
            """{"cells":[{"cell_type":"markdown","source":"<section>kept</section> <script>alert(1)</script>"}]}"""

        val cell = assertNotNull(Jsoup.parse(page(json)).selectFirst(".cell.markdown"))

        assertEquals("kept", cell.text())
        assertNull(cell.selectFirst("section, script"))
    }
}
