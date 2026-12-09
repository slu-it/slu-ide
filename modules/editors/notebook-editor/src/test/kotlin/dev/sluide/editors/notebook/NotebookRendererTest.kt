package dev.sluide.editors.notebook

import dev.sluide.editors.core.TestHighlighters
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.PageAsset
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotebookRendererTest {
    @TempDir
    lateinit var dir: Path

    private val lookup = TestHighlighters.registry::forLanguage

    private fun render(
        json: String,
        session: FakeMarkdownSession = FakeMarkdownSession(emptyList()),
    ) = Jsoup.parse(NotebookRenderer.render(json, dir, lookup, dark = false, session))

    private val notebook =
        """
        {
          "nbformat": 4, "nbformat_minor": 5,
          "metadata": {"language_info": {"name": "python"}},
          "cells": [
            {"cell_type": "markdown", "source": ["# Analysis\n", "Energy ${'$'}E=mc^2${'$'} ![chart](attachment:c.png)"],
             "attachments": {"c.png": {"image/png": "iVBORw0K\nGgo="}}},
            {"cell_type": "code", "execution_count": 3, "source": "import pandas as pd\nprint('hi')",
             "outputs": [
               {"output_type": "stream", "name": "stdout", "text": ["hi\n"]},
               {"output_type": "execute_result", "execution_count": 3,
                "data": {"text/html": "<table><tr><td>1</td></tr></table><script>alert(1)</script>", "text/plain": "df"}},
               {"output_type": "display_data", "data": {"image/png": "AQID\n", "text/plain": "<Figure>"}},
               {"output_type": "display_data", "data": {"image/svg+xml": ["<svg xmlns='http://www.w3.org/2000/svg'/>"]}},
               {"output_type": "error", "ename": "ValueError", "evalue": "bad",
                "traceback": ["\u001b[0;31mValueError\u001b[0m: bad"]}
             ]},
            {"cell_type": "code", "execution_count": null, "source": [], "outputs": []}
          ]
        }
        """.trimIndent()

    @Test
    fun `without Markdown rendering a Markdown cell and a Markdown output show as their text`() {
        val notebook =
            """{"cells":[{"cell_type":"markdown","source":"# <b>Hi</b> ${'$'}x${'$'}"},""" +
                """{"cell_type":"code","source":"x","outputs":[{"output_type":"display_data",""" +
                """"data":{"text/markdown":"*<i>out</i>*"}}]}]}"""

        val html = NotebookRenderer.render(notebook, dir, lookup, dark = false, markdown = null)
        val page = Jsoup.parse(html)

        assertEquals("# <b>Hi</b> ${'$'}x${'$'}", page.selectFirst(".cell.markdown > pre")?.wholeText())
        assertEquals("*<i>out</i>*", page.selectFirst(".cell.code .output > pre")?.wholeText())
        assertTrue(page.select("h1, b, i, .math").isEmpty())
        val preview = NotebookFileViewer(TestHighlighters.registry, null).newPreview() as NotebookPreview
        assertEquals(
            "*<i>out</i>*",
            Jsoup.parse(preview.page(notebook, dir, dark = false)).selectFirst(".output > pre")?.text(),
        )
        preview.detach()
    }

    @Test
    fun `the page loads the notebook's stylesheet after the previews' own`() {
        val styles = render(notebook).select("style").map { it.data() }

        assertTrue(".notebook .cell" !in styles[0], "not in the previews' stylesheet")
        assertTrue(styles.drop(1).any { ".notebook .cell" in it })
    }

    @Test
    fun `code cells are highlighted with their execution count`() {
        val cells = render(notebook).select(".cell.code")

        assertEquals(listOf("In [3]:", "In [ ]:"), cells.map { it.selectFirst(".prompt")?.text() })
        assertEquals("import", cells[0].selectFirst("pre code span.keyword")?.text())
    }

    @Test
    fun `outputs show their richest form, sanitised`() {
        val outputs = assertNotNull(render(notebook).select(".cell.code").first()).select(".output")

        assertEquals("hi", outputs[0].text())
        assertTrue(outputs[0].hasClass("stdout"))
        assertEquals("1", outputs[1].selectFirst("td")?.text())
        assertNull(outputs[1].selectFirst("script"))
        assertEquals("data:image/png;base64,AQID", outputs[2].selectFirst("img")?.attr("src"))
        assertTrue(assertNotNull(outputs[3].selectFirst("img")).attr("src").startsWith("data:image/svg+xml;base64,"))
        assertEquals("ValueError: bad", outputs[4].text())
        assertTrue(outputs[4].hasClass("error"))
    }

    @Test
    fun `the language comes from the kernel when the notebook has no language info`() {
        val page =
            render(
                """{"metadata": {"kernelspec": {"language": "kotlin"}}, "cells": [{"cell_type": "code", "source": "val x = 1"}]}""",
            )

        assertEquals("val", page.selectFirst("code span.keyword")?.text())
    }

    @Test
    fun `a broken file says so`() {
        val error = assertNotNull(render("{ not json").selectFirst(".notebook-error"))
        assertTrue(error.text().startsWith("Not a valid notebook:"))
    }

    @Test
    fun `notebooks of an unexpected shape are no valid notebooks`() {
        val shapes =
            listOf(
                """{"cells":[{"cell_type":"markdown","source":{"a":1}}]}""",
                """{"cells":[{"cell_type":"code","source":["x",{}]}]}""",
                """{"metadata":{"language_info":{"name":{}}},"cells":[]}""",
                "[]",
                "42",
                "{}",
                """{"cells":"x"}""",
                "",
            )
        for (json in shapes) {
            val error = assertNotNull(render(json).selectFirst(".notebook-error"), json)
            assertTrue(error.text().startsWith("Not a valid notebook: "), json)
        }
    }

    @Test
    fun `a notebook without cells is empty, not broken`() {
        val page = render("""{"cells":[]}""")

        assertNull(page.selectFirst(".notebook-error"))
        assertEquals(0, page.select(".cell").size)
    }

    @Test
    fun `HTML outputs that sanitise to nothing fall back to plain text`() {
        val json =
            """{"cells":[{"cell_type":"code","source":"fig","outputs":[{"output_type":"display_data",
            "data":{"text/html":"<div></div><script>Plotly.newPlot()</script>","text/plain":"Figure()"}}]}]}"""

        assertEquals("Figure()", render(json).selectFirst(".output")?.text())
    }

    @Test
    fun `text around and without elements in HTML outputs and Markdown cells is kept`() {
        val json =
            """{"cells":[{"cell_type":"markdown","source":"<section>kept</section>"},
            {"cell_type":"code","source":"x","outputs":[
              {"output_type":"execute_result","data":{"text/html":"Total: <b>42</b>","text/plain":"42"}},
              {"output_type":"display_data","data":{"text/html":"done","text/plain":"<IPython.core.display.HTML>"}}]}]}"""
        val page = render(json)

        // The sanitiser drops the section, its text stays.
        assertEquals("kept", page.selectFirst(".cell.markdown")?.text())
        assertEquals(listOf("Total: 42", "done"), page.select(".output").map { it.text() })
    }

    @Test
    fun `attachments with encoded names, in raw HTML too`() {
        val json =
            """{"cells":[{"cell_type":"markdown","source":"![a](attachment:my%20plot.png) <img src=\"attachment:b.png\">",
            "attachments":{"my plot.png":{"image/png":"AQ=="},"b.png":{"image/png":"Ag=="}}}]}"""

        assertEquals(
            listOf(
                "data:image/png;base64,AQ==",
                "data:image/png;base64,Ag==",
            ),
            render(json).select("img").map {
                it.attr("src")
            },
        )
    }

    @Test
    fun `an error without a traceback shows its name and value`() {
        val json =
            """{"cells":[{"cell_type":"code","source":"x","outputs":[
            {"output_type":"error","ename":"KeyError","evalue":"'a'","traceback":[]}]}]}"""

        val output = assertNotNull(render(json).selectFirst(".output.error"))
        assertEquals("KeyError: 'a'", output.text())
    }

    @Test
    fun `an attachment without an image type gives an image without a source`() {
        val json =
            """{"cells":[{"cell_type":"markdown","source":"![a](attachment:a.txt) ![b](attachment:missing.png)",
            "attachments":{"a.txt":{"text/plain":"x"}}}]}"""

        val images = render(json).select(".cell.markdown img")
        assertEquals(2, images.size)
        assertTrue(images.none { it.hasAttr("src") }, images.toString())
    }

    @Test
    fun `output data of unknown types shows an empty output`() {
        val json =
            """{"cells":[{"cell_type":"code","source":"x","outputs":[
            {"output_type":"display_data","data":{"application/x-custom":"data"}}]}]}"""

        val output = assertNotNull(render(json).selectFirst(".output"))
        assertEquals("", output.text())
        assertEquals(0, output.children().size)
    }

    @Test
    fun `a notebook that fails after a Markdown cell loads none of the session's assets but draws its cells`() {
        val assets =
            listOf(PageAsset("/dev/sluide/editors/preview/fold-tree.css", PageAsset.Kind.STYLE))
        val markdown = FakeMarkdownSession(assets)
        val valid = """{"cells":[{"cell_type":"markdown","source":"x"}]}"""
        val broken = """{"cells":[{"cell_type":"markdown","source":"x"},{"cell_type":"code","source":["x",{}]}]}"""

        val broken1 = NotebookRenderer.render(broken, dir, lookup, false, markdown)
        val valid1 = NotebookRenderer.render(valid, dir, lookup, false, markdown)

        assertTrue("Not a valid notebook" in broken1)
        val styles = { html: String -> Jsoup.parse(html).select("style").size }
        assertEquals(styles(broken1) + 1, styles(valid1), "only a valid page loads the session's assets")
        assertEquals(2, markdown.inserted.size, "the placeholders of a failed page are drawn too")
    }

    @Test
    fun `Markdown cells and Markdown outputs go to the session, named after the cell and its output`() {
        val markdown = FakeMarkdownSession(emptyList())
        val json =
            """{"cells":[{"cell_type":"code","source":"x","outputs":[]},{"cell_type":"markdown","source":"# Cell"},""" +
                """{"cell_type":"code","source":"y","outputs":[{"output_type":"display_data",""" +
                """"data":{"text/markdown":"out"}}]}]}"""

        val page = render(json, markdown)

        assertEquals(listOf("# Cell" to "Cell 2, line", "out" to "Cell 3 output, line"), markdown.bodies)
        assertEquals("# Cell", page.selectFirst(".cell.markdown")?.text())
        assertEquals("out", page.selectFirst(".cell.code .output")?.text())
        assertEquals(1, markdown.inserted.size, "one insert for the whole page")
    }

    @Test
    fun `raw cells show their text`() {
        val json = """{"cells":[{"cell_type":"raw","source":["<b>raw</b>\n","*text*"]}]}"""

        assertEquals("<b>raw</b>\n*text*", render(json).selectFirst(".cell.raw pre")?.wholeText())
    }

    @Test
    fun `each view's preview has its own session, which renders it again and closes with it`() {
        val markdown = FakeMarkdown()
        val viewer = NotebookFileViewer(TestHighlighters.registry, markdown)
        assertNotSame(viewer.newPreview(), viewer.newPreview())
        val preview = viewer.newPreview()
        val session = markdown.sessions.last()
        var rerenders = 0
        preview.attach({ rerenders++ }) { null }

        markdown.rerender()

        assertEquals(1, rerenders)
        assertEquals(4, markdown.sessions.size, "the viewer's, and one per preview")
        assertFalse(session.closed)
        preview.detach()
        assertTrue(session.closed)
    }

    @Test
    fun `the viewer's previews highlight code cells through the registry and zoom as documents`() {
        val viewer = NotebookFileViewer(TestHighlighters.registry, null)
        val preview = viewer.newPreview() as NotebookPreview
        val json =
            """{"metadata":{"language_info":{"name":"kotlin"}},"cells":[{"cell_type":"code","source":"val y = 2"}]}"""

        val page = Jsoup.parse(preview.page(json, dir, dark = false))

        assertEquals("val", page.selectFirst(".cell.code span.keyword")?.text())
        assertFalse(preview.zooms, "notebooks zoom as documents, without Fit")
        assertEquals(setOf("ipynb"), viewer.fileExtensions)
    }

    @Test
    fun `a page built off the FX thread is the page the preview shows, loaded whole`() {
        val viewer = NotebookFileViewer(TestHighlighters.registry, FakeMarkdown())
        val shown = (viewer.newPreview() as NotebookPreview).page(notebook, dir, dark = true)
        val preview = viewer.newPreview()

        val thread = Executors.newSingleThreadExecutor()
        val built =
            try {
                thread.submit<BuiltPage> { preview.build(notebook, dir.resolve("a.ipynb"), true, dir, null) }.get()
            } finally {
                thread.shutdown()
            }

        assertEquals(shown, built.html)
        assertNull(built.problem)
        assertEquals(LiveUpdate.RELOAD, preview.liveUpdate)
    }

    @Test
    fun `a page built of an invalid notebook has the parser's message as its problem`() {
        val preview = NotebookFileViewer(TestHighlighters.registry, FakeMarkdown()).newPreview()

        // The last one fails after a cell it rendered: the page shows only the message.
        val broken = """{"cells":[{"cell_type":"raw","source":"first"},{"cell_type":"code","source":["x",{}]}]}"""
        for (json in listOf("{ not json", """{"cells":"x"}""", broken)) {
            val built = preview.build(json, dir.resolve("a.ipynb"), false, dir, null)

            val error = assertNotNull(Jsoup.parse(built.html).selectFirst(".notebook-error"))
            assertEquals(error.text(), built.problem, json)
            assertEquals(
                listOf(error.outerHtml()),
                Jsoup
                    .parseBodyFragment(built.body)
                    .body()
                    .children()
                    .map { it.outerHtml() },
            )
        }
    }
}
