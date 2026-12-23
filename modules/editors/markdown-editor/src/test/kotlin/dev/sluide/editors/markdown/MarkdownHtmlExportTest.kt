package dev.sluide.editors.markdown

import dev.sluide.editors.mermaidrendering.MermaidAssets
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.FenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FetchedImage
import dev.sluide.editors.preview.FigureAssets
import dev.sluide.editors.preview.text
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkdownHtmlExportTest {
    @TempDir
    lateinit var dir: Path

    private val fetched = mutableListOf<URI>()
    private val png = byteArrayOf(1, 2, 3)

    /** What the fake typesetter was asked for. */
    private val asked = mutableListOf<List<MathSource>>()

    /** Typesets `$tex` as `<b>tex</b>`, but not `nope`. */
    private val typesetter =
        MathTypesetter { math ->
            asked += math
            math.map { if (it.tex == "nope") null else "<b class=\"katex\">${it.tex}</b>" }
        }

    private fun export(
        images: Map<String, FetchedImage> = emptyMap(),
        fences: List<FenceRenderer> = listOf(AssetFenceRenderer()),
    ) = MarkdownHtmlExport(
        TestHighlighters.lookup,
        FenceRenderers(fences),
        {
            fetched += it
            images[it.toString()]
        },
        typesetter,
    )

    private fun page(
        text: String,
        export: MarkdownHtmlExport = export(),
    ) = export.render(dir.resolve("notes.md"), text)

    @Test
    fun `the page and the stylesheet are named after the file`() {
        val export = export()
        assertEquals(Path("/a/notes.html"), export.target(Path("/a/notes.md")))
        assertEquals(Path("/a/README.html"), export.target(Path("/a/README.markdown")))
        assertEquals(Path("/a/notes.css"), export.stylesheet(Path("/a/notes.md")))
        assertEquals(Path("/a/README.css"), export.stylesheet(Path("/a/README.markdown")))
    }

    @Test
    fun `writing puts the page into the target and returns the problems`() {
        val export = export()
        assertEquals("HTML", export.label)
        val target = dir.resolve("out.html")
        val problems = export.write(dir.resolve("notes.md"), "# Written\n\n![b](missing.png)\n", target)
        assertEquals(listOf("Image not embedded: missing.png"), problems)
        assertTrue(target.readText().contains("Written"))
    }

    @Test
    fun `local and remote images are embedded`() {
        dir.resolve("local.png").writeBytes(png)
        val remote = FetchedImage("image/png", png)
        val page =
            page(
                "![a](local.png) ![b](https://example.test/b.png)",
                export(
                    mapOf("https://example.test/b.png" to remote),
                ),
            )
        val srcs = Jsoup.parse(page.html).select("img").map { it.attr("src") }
        assertTrue(srcs.all { it.startsWith("data:image/png;base64,") }, srcs.toString())
        assertEquals(emptyList(), page.problems)
    }

    @Test
    fun `images that cannot be embedded keep their source and are listed`() {
        val page = page("![a](https://example.test/a.png) ![b](missing.png) ![c](https://example.test/a.png)")
        val srcs = Jsoup.parse(page.html).select("img").map { it.attr("src") }
        assertEquals(listOf("https://example.test/a.png", "missing.png", "https://example.test/a.png"), srcs)
        assertEquals(
            listOf("Image not embedded: https://example.test/a.png", "Image not embedded: missing.png"),
            page.problems,
        )
        assertEquals(1, fetched.size)
    }

    @Test
    fun `the stylesheet beside the file comes last`() {
        assertEquals(2, Jsoup.parse(page("# Hi").html).select("style").size)
        dir.resolve("notes.css").writeText("a::before { content: '</STYLE><b>' }")
        assertEquals(3, Jsoup.parse(page("# Hi").html).select("style").size)
        assertTrue(page("# Hi").html.contains("<\\/STYLE><b>"))
        dir.resolve("notes.css").writeText("h1 { color: red }")
        val styles = Jsoup.parse(page("# Hi").html).select("style").map { it.data() }
        assertEquals("h1 { color: red }", styles.last().trim())
        assertEquals(3, styles.size)
    }

    @Test
    fun `the page has the file name as title`() {
        assertEquals("notes.md", Jsoup.parse(page("# Hi").html).title())
    }

    @Test
    fun `front matter is exported as a code block, not as a heading`() {
        val html = Jsoup.parse(page("---\ntitle: Notes\n---\n\n# Body\n").html)

        assertEquals(1, html.select("pre.front-matter").size)
        assertTrue(html.select("h2").isEmpty())
    }

    @Test
    fun `math is typeset, and a fence beside it is left to its renderer`() {
        val page = page("Inline \$x\$.\n\n```math\ny\n```\n\n```diagram\nA\n```\n")
        assertEquals(listOf("x" to false, "y" to true), asked.flatten().map { it.tex to it.display })
        val doc = Jsoup.parse(page.html)
        assertEquals(listOf("span", "div"), doc.select(".math-rendered").map { it.tagName() })
        assertEquals(listOf(false, true), doc.select(".math-rendered").map { it.hasClass("display") })
        assertEquals("x", doc.selectFirst("span.math-rendered > b.katex")?.text())
        assertTrue(doc.select(".math").isEmpty())
        assertEquals(emptyList(), page.problems)
    }

    @Test
    fun `the page has no script but the theme script, references nothing and has no source offsets`() {
        val html = page("Inline \$x\$ and `code`.\n\n```diagram\nA\n```\n").html
        val doc = Jsoup.parse(html)
        assertTrue(
            doc
                .select("script")
                .single()
                .data()
                .contains("matchMedia("),
        )
        assertTrue(doc.select("[src]:not(img), link").isEmpty())
        assertFalse(html.contains(MermaidAssets.LIBRARY.text().take(SAMPLE)))
        assertTrue(html.contains(MermaidAssets.STYLE.text().take(SAMPLE)), "a fence's stylesheet is exported")
        assertFalse(html.contains(MathAssets.KATEX.text().take(SAMPLE)))
        assertFalse("data-o" in html, "the preview's text runs are not exported")
    }

    @Test
    fun `an export with an image and a diagram has nothing to maximize them with`() {
        dir.resolve("local.png").writeBytes(png)

        val html = page("![a](local.png)\n\n```fake\nA\n```\n", export(fences = listOf(FakeFenceRenderer()))).html

        assertEquals(1, Jsoup.parse(html).select("img").size)
        assertEquals(1, Jsoup.parse(html).select("p.drawn").size)
        // The icon's class and a name of the script's.
        for (mark in listOf("figure-maximize", "figuresChanged = function")) {
            assertTrue(mark in FigureAssets.SCRIPT.text(), mark)
            assertFalse(mark in html, mark)
        }
    }

    @Test
    fun `the page is small, apart from KaTeX's fonts with math`() {
        val diagram = page("```diagram\nA\n```\n").html
        assertTrue(diagram.length < SMALL, "${diagram.length}")
        assertFalse(diagram.contains("KaTeX_Main"))
        assertFalse(diagram.contains(".plantuml-diagram"), "no stylesheet of fences it has none of")
        val math = page("\$x\$\n\n```diagram\nA\n```\n").html
        assertTrue(math.contains("KaTeX_Main"))
        assertTrue(math.length < SMALL + MathAssets.KATEX_STYLE.text().length, "${math.length}")
    }

    @Test
    fun `inline display math stays in its paragraph`() {
        val doc = Jsoup.parse(page("Text \$\$x\$\$ more.\n").html)
        val paragraph = doc.select("p").single()
        assertEquals("x", paragraph.select("> span.math-rendered.display").single().text())
        assertTrue(paragraph.text().endsWith(" more."), paragraph.text())
    }

    @Test
    fun `math that is not typeset keeps its source and is reported once`() {
        val page = page("\$nope\$ and \$x\$ and\n\n```math\nnope\n```\n")
        val doc = Jsoup.parse(page.html)
        assertEquals(listOf("nope", "nope"), doc.select(".math").map { it.text() })
        assertTrue(".math.display" in doc.select("style").html(), "the math stylesheet")
        assertEquals(1, doc.select(".math-rendered").size)
        assertEquals(listOf("Math could not be typeset"), page.problems)
    }

    @Test
    fun `fences of a renderer are drawn by its session for the page, which reports their problems`() {
        val fake = FakeFenceRenderer()

        val page =
            MarkdownHtmlExport(TestHighlighters.lookup, fake.registry(), { null }, typesetter)
                .render(dir.resolve("notes.md"), "# Notes\n\n```fake\nA -> B\n```\n")

        assertEquals(listOf("drawn A -> B"), Jsoup.parse(page.html).select("p.drawn").map { it.text() })
        assertEquals(listOf("fake problem"), page.problems)
        assertTrue(fake.sessions.single().closed, "the export's session is closed")
    }

    private companion object {
        /** The largest page without math, in characters. */
        const val SMALL = 200_000

        /** How much of a library is looked for. */
        const val SAMPLE = 200
    }
}
