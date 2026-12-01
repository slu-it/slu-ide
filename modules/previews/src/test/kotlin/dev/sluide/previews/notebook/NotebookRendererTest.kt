package dev.sluide.previews.notebook

import dev.sluide.plantuml.Diagram
import dev.sluide.plantuml.Rendering
import dev.sluide.previews.TestFences
import dev.sluide.previews.TestHighlighters
import dev.sluide.previews.markdown.MathAssets
import dev.sluide.previews.markdown.MermaidAssets
import dev.sluide.previews.plantuml.PlantUmlHtml
import dev.sluide.previews.preview.FakeFenceRenderer
import dev.sluide.previews.preview.FenceBlock
import dev.sluide.previews.preview.text
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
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

    private fun render(json: String) =
        Jsoup.parse(NotebookRenderer.render(json, dir, TestHighlighters.lookup, dark = false, TestFences.markdown()))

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

        val html = NotebookRenderer.render(notebook, dir, TestHighlighters.lookup, dark = false, markdown = null)
        val page = Jsoup.parse(html)

        assertEquals("# <b>Hi</b> ${'$'}x${'$'}", page.selectFirst(".cell.markdown > pre")?.wholeText())
        assertEquals("*<i>out</i>*", page.selectFirst(".cell.code .output > pre")?.wholeText())
        assertTrue(page.select("h1, b, i, .math").isEmpty())
        assertFalse(MathAssets.KATEX.text() in html)
        val preview = NotebookFileViewer(TestHighlighters.registry, null).newPreview() as NotebookPreview
        assertEquals(
            "*<i>out</i>*",
            Jsoup.parse(preview.page(notebook, dir, dark = false)).selectFirst(".output > pre")?.text(),
        )
        preview.detach()
    }

    @Test
    fun `a notebook that fails after its math and diagrams loads neither on its error page`() {
        // The code cell's source holds an object, which fails the page after the Markdown cell was rendered.
        val notebook =
            """{"cells":[{"cell_type":"markdown","source":"${'$'}x${'$'}\n\n```mermaid\ngraph TD; A-->B\n```\n"},""" +
                """{"cell_type":"code","source":["x",{}]}]}"""

        val html =
            NotebookRenderer.render(
                notebook,
                dir,
                TestHighlighters.lookup,
                false,
                TestFences.markdown(TestFences.sessions()),
            )

        assertTrue("Not a valid notebook" in html)
        assertFalse(MathAssets.KATEX.text() in html || MermaidAssets.LIBRARY.text() in html)
    }

    @Test
    fun `a markdown cell between thematic breaks is not front matter`() {
        val page =
            render("""{"cells":[{"cell_type":"markdown","source":["---\n","### Exercise 1\n","---"]}]}""")

        assertEquals(2, page.select(".cell.markdown hr").size)
        assertEquals("Exercise 1", page.selectFirst(".cell.markdown h3")?.text())
        assertTrue(page.select("pre.front-matter").isEmpty())
    }

    @Test
    fun `markdown cells are rendered with math and attached images`() {
        val page = render(notebook)

        assertEquals("Analysis", page.selectFirst(".cell.markdown h1")?.text())
        assertEquals("E=mc^2", page.selectFirst(".cell.markdown .math")?.text())
        assertEquals("data:image/png;base64,iVBORw0KGgo=", page.selectFirst(".cell.markdown img")?.attr("src"))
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
    fun `raw cells show their text, Markdown outputs are rendered`() {
        val json =
            """{"cells":[{"cell_type":"raw","source":["<b>raw</b>\n","*text*"]},
            {"cell_type":"code","source":"x","outputs":[{"output_type":"display_data",
              "data":{"text/markdown":"**bold** <script>alert(1)</script>","text/plain":"<Markdown>"}}]}]}"""
        val page = render(json)

        assertEquals("<b>raw</b>\n*text*", page.selectFirst(".cell.raw pre")?.wholeText())
        val output = assertNotNull(page.selectFirst(".output"))
        assertEquals("bold", output.selectFirst("strong")?.text())
        assertNull(output.selectFirst("script"))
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

    /** Two cells with PlantUML fences after a code cell: the second fence's third line has an error. */
    private val fences =
        """{"cells":[{"cell_type":"code","source":"x","outputs":[]},
        {"cell_type":"markdown","source":["Intro\n","\n","```plantuml\n","A -> B\n","```"]},
        {"cell_type":"markdown","source":"```puml\nA -> B\nB -> A\nbad\n```\n"}]}"""

    @Test
    fun `PlantUML fences in Markdown cells are drawn in the cell's lines, an error names the cell and its line`() {
        val asked = mutableListOf<Pair<String, Int>>()
        val page =
            Jsoup.parse(
                NotebookRenderer.render(
                    fences,
                    dir,
                    TestHighlighters.lookup,
                    dark = false,
                    TestFences.markdown(
                        TestFences.plantUml { source, firstLine ->
                            asked += source to firstLine
                            // As the engine counts: the line of the source's position from firstLine on.
                            val bad = source.lines().indexOf("bad")
                            val diagram =
                                if (bad <
                                    0
                                ) {
                                    Diagram.Drawn("<svg/>", "<svg/>")
                                } else {
                                    Diagram.Failed("Syntax?", firstLine + bad)
                                }
                            Rendering(listOf(diagram), false)
                        },
                    ),
                ),
            )

        assertEquals(2, asked.size)
        assertEquals(listOf("2", "0"), page.select(".cell.markdown div.plantuml").map { it.attr("data-line") })
        assertEquals(1, page.select(".cell.markdown img.plantuml-light").size)
        assertEquals("Cell 3, line 4: Syntax?", page.selectFirst("pre.plantuml-error")?.text())
    }

    @Test
    fun `each view's preview highlights code cells and a Markdown cell's fenced code through the registry`() {
        val preview =
            NotebookFileViewer(
                TestHighlighters.registry,
                TestFences.rendering(),
            ).newPreview() as NotebookPreview
        val notebook =
            """{"metadata":{"language_info":{"name":"kotlin"}},"cells":[""" +
                """{"cell_type":"markdown","source":"```kotlin\nval x = 1\n```\n"},""" +
                """{"cell_type":"code","source":"val y = 2","outputs":[]}]}"""

        val page = Jsoup.parse(preview.page(notebook, dir, dark = false))

        assertEquals("val", page.selectFirst(".cell.markdown span.keyword")?.text())
        assertEquals("val", page.selectFirst(".cell.code span.keyword")?.text())
    }

    @Test
    fun `each view's preview draws PlantUML fences and renders again when a drawing arrives, until detached`() {
        val viewer = NotebookFileViewer(TestHighlighters.registry, TestFences.rendering())
        assertNotSame(viewer.newPreview(), viewer.newPreview())
        val requests = mutableListOf<CompletableFuture<Rendering>>()
        val fxQueue = ArrayDeque<Runnable>()
        var rerenders = 0

        fun preview() =
            NotebookPreview(
                TestFences.rendering(
                    TestFences.with { _, _ ->
                        CompletableFuture<Rendering>().also {
                            requests += it
                        }
                    },
                ),
                TestHighlighters.lookup,
                fxQueue::addLast,
            ).apply { attach({ rerenders++ }) { null } }

        fun arrive() {
            requests.forEach { it.complete(Rendering(listOf(Diagram.Drawn("<svg/>", "<svg/>")), false)) }
            while (fxQueue.isNotEmpty()) fxQueue.removeFirst().run()
        }
        val preview = preview()

        val drawing = Jsoup.parse(preview.page(fences, dir, dark = false))
        assertEquals(PlantUmlHtml.DRAWING, drawing.selectFirst(".cell.markdown p.diagram-note")?.text())
        arrive()
        assertEquals(1, rerenders)
        assertEquals(2, Jsoup.parse(preview.page(fences, dir, dark = false)).select("div.plantuml").size)
        assertEquals(2, requests.size)

        val detached = preview()
        detached.page(fences, dir, dark = false)
        detached.detach()
        arrive()
        assertEquals(1, rerenders, "no rerender after detach")
    }

    @Test
    fun `a page that breaks after a fence leaves no placeholder behind, an edited fence keeps its drawing`() {
        val drawn = "@startuml\nA->B\n@enduml\n"
        val diagrams =
            TestFences.markdown(
                TestFences.plantUml { source, _ ->
                    if (source == drawn) Rendering(listOf(Diagram.Drawn("<svg>old</svg>", "<svg/>")), false) else null
                },
            )

        fun render(
            fence: String,
            more: String = "",
        ) = NotebookRenderer.render(
            """{"cells":[{"cell_type":"markdown","source":"```plantuml\n$fence\n```"}$more]}""",
            dir,
            TestHighlighters.lookup,
            dark = false,
            diagrams,
        )
        render("A->B")
        // The code cell's source holds an object, which fails the page after the fence's placeholder was written.
        assertTrue("Not a valid notebook" in render("A->B", """,{"cell_type":"code","source":["x",{}]}"""))

        val page = Jsoup.parse(render("A->B : edited"))

        assertEquals(1, page.select("img.plantuml-light").size)
    }

    @Test
    fun `an edited fence in a later cell shows its previous drawing, numbered across the page`() {
        val drawn = "@startuml\nA -> B\n@enduml\n"
        val diagrams =
            TestFences.markdown(
                TestFences.plantUml { source, _ ->
                    if (source == drawn) Rendering(listOf(Diagram.Drawn("<svg>old</svg>", "<svg/>")), false) else null
                },
            )

        fun cells(second: String) =
            """{"cells":[{"cell_type":"markdown","source":"```plantuml\nC -> D\n```"},""" +
                """{"cell_type":"code","source":"x","outputs":[]},""" +
                """{"cell_type":"markdown","source":"```plantuml\n$second\n```"}]}"""
        NotebookRenderer.render(cells("A -> B"), dir, TestHighlighters.lookup, dark = false, diagrams)

        val page =
            Jsoup.parse(
                NotebookRenderer.render(cells("A -> B : edited"), dir, TestHighlighters.lookup, dark = false, diagrams),
            )

        val shown = page.select(".cell.markdown").map { it.select("img.plantuml-light").size }
        assertEquals(listOf(0, 1), shown)
    }

    @Test
    fun `Mermaid fences in Markdown cells and in Markdown outputs are left to the page's script`() {
        val notebook =
            """{"cells":[{"cell_type":"markdown","source":"```mermaid\ngraph TD; A-->B\n```\n"},""" +
                """{"cell_type":"code","source":"x","outputs":[{"output_type":"display_data",""" +
                """"data":{"text/markdown":"```mermaid\ngraph TD; C-->D\n```\n"}}]}]}"""

        val html =
            NotebookRenderer.render(
                notebook,
                dir,
                TestHighlighters.lookup,
                false,
                TestFences.markdown(TestFences.sessions()),
            )
        val page = Jsoup.parse(html)

        assertEquals(
            listOf("graph TD; A-->B\n", "graph TD; C-->D\n"),
            page.select("pre.mermaid").map { it.attr("data-source") },
        )
        assertTrue(MermaidAssets.LIBRARY.text() in html && "sluide.renderDiagrams()" in html, "the page loads Mermaid")
        val code = """{"cells":[{"cell_type":"markdown","source":"```kotlin\nval x = 1\n```\n"}]}"""
        val without =
            NotebookRenderer.render(
                code,
                dir,
                TestHighlighters.lookup,
                false,
                TestFences.markdown(TestFences.sessions()),
            )
        assertFalse(MermaidAssets.LIBRARY.text() in without, "only a page with a diagram")
    }

    @Test
    fun `fences of Markdown cells reach the renderer's session in the cell's lines, named after the cell`() {
        val fake = FakeFenceRenderer()
        val notebook =
            """{"cells":[{"cell_type":"code","source":"x","outputs":[]},""" +
                """{"cell_type":"markdown","source":"Intro\n\n```fake\nA\n```\n"}]}"""

        val page =
            Jsoup.parse(
                NotebookRenderer.render(
                    notebook,
                    dir,
                    TestHighlighters.lookup,
                    dark = false,
                    TestFences.markdown(fake.registry().sessions({}, Runnable::run)),
                ),
            )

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

        val page =
            Jsoup.parse(
                NotebookRenderer.render(
                    notebook,
                    dir,
                    TestHighlighters.lookup,
                    dark = false,
                    TestFences.markdown(fake.registry().sessions({}, Runnable::run)),
                ),
            )

        assertEquals(listOf(FenceBlock("fake", "B\n", 0, 2, "Cell 2 output, line")), fake.sessions.single().blocks)
        assertEquals(listOf("drawn B"), page.select(".cell.code .output p.drawn").map { it.text() })
    }

    @Test
    fun `each view's preview has its own sessions, which render it again and close with it`() {
        val fake = FakeFenceRenderer()
        val viewer = NotebookFileViewer(TestHighlighters.registry, TestFences.rendering(fake.registry()))
        val preview = viewer.newPreview()
        val session = fake.sessions.last()
        var rerenders = 0
        preview.attach({ rerenders++ }) { null }

        session.rerender()
        viewer.newPreview()

        assertEquals(1, rerenders)
        assertEquals(3, fake.sessions.size, "the viewer's, and one per view")
        assertFalse(session.closed)
        preview.detach()
        assertTrue(session.closed)
    }
}
