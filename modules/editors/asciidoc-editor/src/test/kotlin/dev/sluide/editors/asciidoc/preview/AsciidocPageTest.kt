package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.DiagramBlock
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions.Companion.result
import dev.sluide.editors.asciidoc.engine.asciidoctorStylesheet
import dev.sluide.editors.core.syntaxHighlighters
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSession
import dev.sluide.editors.preview.FigureAssets
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.text
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The page of a conversion. The bodies are shaped like the real engine's (checked against `AsciidocEngine` on
 * 2026-12-10: a listing is `div.listingblock > div.content > pre.highlight > code.language-x[data-lang]`, a callout a
 * `b.conum` inside that `code`, a diagram `pre[data-asciidoc-diagram][data-line]` with the escaped code).
 */
class AsciidocPageTest {
    @TempDir
    lateinit var dir: Path

    private val highlighters = syntaxHighlighters()

    private val page = AsciidocPage({ highlighters.forLanguage(it) })

    private val fake = FakeFenceRenderer()

    /** The fake renderer for the diagram languages of AsciiDoc. */
    private val diagrams =
        FenceRenderers(
            listOf(
                object : FenceRenderer by fake {
                    override val languages = setOf("plantuml", "mermaid")
                },
            ),
        )

    private val sessions = diagrams.sessions({}, Runnable::run)

    private fun built(
        body: String,
        blocks: List<DiagramBlock> = emptyList(),
    ): Document = Jsoup.parse(page.built(result(body, blocks), dir, sessions, "").html)

    @Test
    fun `diagram blocks are drawn by their fence renderer, with 1-based first content lines`() {
        val blocks =
            listOf(
                DiagramBlock("plantuml", "a -> b", 19, 20),
                DiagramBlock("mermaid", "graph TD; A-->B", 24, 24),
            )
        val document =
            built(
                """<pre data-asciidoc-diagram="plantuml" data-line="19">a -&gt; b</pre>
                |<div class="paragraph" data-line="22"><p>Between</p></div>
                |<pre data-asciidoc-diagram="mermaid" data-line="24">graph TD; A--&gt;B</pre>
                """.trimMargin(),
                blocks,
            )

        assertEquals(
            listOf(
                FenceBlock("plantuml", "a -> b", 19, 21, "Line"),
                FenceBlock("mermaid", "graph TD; A-->B", 24, 25, "Line"),
            ),
            fake.sessions.single().blocks,
        )
        assertEquals(listOf("drawn a -> b", "drawn graph TD; A-->B"), document.select("p.drawn").map { it.text() })
        assertEquals(0, document.select("pre, [onclick]").size, "the placeholders are sanitised and replaced")
    }

    @Test
    fun `a diagram block nobody draws and a passthrough's look-alike stay code`() {
        val document =
            built(
                """<pre data-asciidoc-diagram="plantuml" data-line="2">skip
                |</pre><pre data-asciidoc-diagram="mermaid" data-line="6">written by hand</pre>
                """.trimMargin(),
                listOf(DiagramBlock("plantuml", "skip\n", 2, 3)),
            )

        assertEquals(listOf("skip\n", "written by hand"), document.select("pre").map { it.wholeText() })
        assertEquals(0, document.select("[data-asciidoc-diagram], .drawn").size)
    }

    @Test
    fun `a source listing is highlighted through the registry`() {
        val document =
            built(
                """<div class="listingblock" data-line="8"><div class="content">
                |<pre class="highlight"><code class="language-kotlin" data-lang="kotlin">val x = "a"</code></pre>
                |</div></div>
                """.trimMargin(),
            )

        val code = assertNotNull(document.selectFirst("pre.highlight > code.language-kotlin"))
        assertEquals("val", code.selectFirst("span.keyword")?.text())
        assertEquals("\"a\"", code.selectFirst("span.string")?.text())
        assertEquals("val x = \"a\"", code.text())
    }

    @Test
    fun `a listing with a callout stays as Asciidoctor wrote it`() {
        val document =
            built(
                """<div class="listingblock" data-line="13"><div class="content">
                |<pre class="highlight"><code class="language-kotlin" data-lang="kotlin">val x = 1 // <b class="conum">(1)</b></code></pre>
                |</div></div>
                """.trimMargin(),
            )

        val code = assertNotNull(document.selectFirst("pre.highlight > code.language-kotlin"))
        assertEquals("(1)", code.selectFirst("b.conum")?.text())
        assertNull(code.selectFirst("span.keyword"))
    }

    @Test
    fun `every page loads the figure assets, before those of its diagrams`() {
        val asset = PageAsset("/dev/sluide/editors/asciidoc/preview/fence-asset.js", PageAsset.Kind.SCRIPT)
        val withAsset =
            object : FenceRenderer by fake {
                override val languages = setOf("plantuml")

                override fun session(
                    rerender: () -> Unit,
                    runLater: (Runnable) -> Unit,
                ): FenceSession {
                    val session = fake.session(rerender, runLater)
                    return object : FenceSession by session {
                        override fun assets() = listOf(asset)
                    }
                }
            }
        val body = """<pre data-asciidoc-diagram="plantuml" data-line="0">a -&gt; b</pre>"""
        val blocks = listOf(DiagramBlock("plantuml", "a -> b", 0, 1))
        val fences = FenceRenderers(listOf(withAsset)).sessions({}, Runnable::run)

        val plain = built("<p>x</p>")
        val diagram = Jsoup.parse(page.built(result(body, blocks), dir, fences, "").html)

        for (document in listOf(plain, diagram)) {
            assertTrue(FigureAssets.STYLE.text().trim() in document.select("style").map { it.data().trim() })
        }
        val scripts = diagram.select("script").map { it.data().trim() }
        val figures = scripts.indexOf(FigureAssets.SCRIPT.text().trim())
        assertTrue(figures >= 0, "a page with a diagram")
        assertTrue(figures < scripts.indexOf(asset.text().trim()), "before the diagrams' scripts")
        assertTrue(FigureAssets.SCRIPT.text().trim() in plain.select("script").map { it.data().trim() })
    }

    @Test
    fun `the page has Asciidoctor's stylesheet after the preview's`() {
        val styles = built("<p>x</p>").select("head > style").map { it.data() }

        assertTrue(styles.first().contains(".keyword"), "the preview's first: the token colours")
        assertTrue(styles.last().contains("Asciidoctor default stylesheet"))
        assertTrue(styles.last().contains(".admonitionblock>table td.icon"))
    }

    @Test
    fun `the body stays light and is wrapped as Asciidoctor's content`() {
        val document = built("""<div class="paragraph" data-line="0"><p>Text</p></div>""")

        assertEquals(listOf("always-light"), document.body().classNames().toList())
        assertEquals("Text", document.selectFirst("body > div#content > div.paragraph[data-line=0] > p")?.text())
    }

    @Test
    fun `a message page has another frame than a rendered page`() {
        val message = AsciidocPage.message("Starting Asciidoctor…")
        val rendered = page.built(result("<p>x</p>"), dir, sessions, "")

        assertEquals("Starting Asciidoctor…", Jsoup.parse(message.html).selectFirst("body p")?.text())
        assertEquals(
            listOf("always-light"),
            Jsoup
                .parse(message.html)
                .body()
                .classNames()
                .toList(),
        )
        assertNotEquals(rendered.frame, message.frame)
        assertNull(message.problem)
    }

    @Test
    fun `the stylesheet of the gem imports nothing`() {
        // Its one @import (of Google's fonts) is commented out in 2.0.26; withoutRemote drops it all the same.
        assertTrue("@import \"https://fonts.googleapis.com" in asciidoctorStylesheet())
        assertNull(REMOTE.find(withoutRemote(asciidoctorStylesheet()))?.value)
    }

    @Test
    fun `a stylesheet's imports and remote urls are dropped`() {
        val css =
            """@import url(https://evil.example/a.css);
            |@import "//evil.example/b.css" screen;
            |body { background: url( 'HTTPS://evil.example/c.png' ) no-repeat; color: red }
            |.icon { background-image: url(//evil.example/d.png) }
            |.local { background-image: url(data:image/png;base64,AAAA) }
            """.trimMargin()
        val hostile = AsciidocPage({ null }, css)

        val html = hostile.built(result("<p>x</p>"), dir, sessions, "").html

        assertNull(REMOTE.find(html)?.value)
        assertTrue("color: red" in html)
        assertTrue("url(data:image/png;base64,AAAA)" in html)
    }

    @Test
    fun `remote resources in the document are not loaded`() {
        // As a passthrough block writes them: Asciidoctor copies its content unchanged.
        val document =
            built(
                """<img src="https://evil.example/x.png" alt="remote"><img src="//evil.example/y.png">
                |<img src=" HTTP://evil.example/z.png"><style>@import url(https://evil.example/x.css);</style>
                |<link rel="stylesheet" href="https://evil.example/l.css"><p style="background: url(https://evil.example/s.png)">s</p>
                |<video src="https://evil.example/v.mp4"></video><iframe src="https://evil.example/f"></iframe>
                |<a href="javascript:alert(1)">j</a><a href="https://example.com/page">web</a>
                """.trimMargin(),
            )

        val html = document.outerHtml()
        assertNull(REMOTE.find(html)?.value, html)
        assertEquals(listOf("remote", ""), document.select("img").map { it.attr("alt") }.take(2))
        assertEquals(listOf("", "https://example.com/page"), document.select("a").map { it.attr("href") })
    }

    @Test
    fun `local images stay embedded`() {
        dir.resolve("dot.png").writeBytes(byteArrayOf(1, 2, 3))

        val document =
            built(
                """<div class="imageblock" data-line="0"><div class="content"><img src="dot.png" alt="Dot"></div></div>""",
            )

        assertEquals("data:image/png;base64,AQID", document.selectFirst("img")?.attr("src"))
    }

    private companion object {
        /** What a page would load from off the machine: an import, a link, a `url()` or a resource attribute. */
        val REMOTE =
            Regex(
                """(?i)@import|<link\b|url\(\s*['"]?\s*(?:https?:|//)|""" +
                    """\b(?:src|srcset|poster|background|data)\s*=\s*["']?\s*(?:https?:|//)""",
            )
    }
}
