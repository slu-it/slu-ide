package dev.sluide.previews.markdown

import dev.sluide.editors.mermaidrendering.MermaidAssets
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.FenceBlock
import dev.sluide.previews.AssetFences
import dev.sluide.previews.TestHighlighters
import org.jsoup.Jsoup
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Markdown for other pages: the [CommonMarkRendering] bean and its sessions. */
class CommonMarkRenderingTest {
    @TempDir
    lateinit var dir: Path

    private val fake = FakeFenceRenderer()

    @Test
    fun `a body is the sanitised Markdown with local images and its fences' placeholders, named by the label`() {
        dir.resolve("a.png").writeBytes(byteArrayOf(1, 2, 3))
        var rerenders = 0
        val session =
            CommonMarkRendering(
                TestHighlighters.lookup,
                fake.registry(),
            ).session({ rerenders++ }, Runnable::run)

        val body =
            Jsoup
                .parseBodyFragment(
                    session.body("# Hi\n\n![a](a.png) <script>x()</script>\n\n```fake\nA\n```\n", dir, "Cell 2, line"),
                ).body()

        assertEquals("Hi", body.selectFirst("h1")?.text())
        assertEquals("data:image/png;base64,AQID", body.selectFirst("img")?.attr("src"))
        assertTrue(body.select("script, [onclick]").isEmpty())
        assertEquals(listOf(FenceBlock("fake", "A\n", 4, 6, "Cell 2, line")), fake.sessions.single().blocks)
        assertEquals("A", body.selectFirst("div.fake")?.text())
        fake.sessions.single().rerender()
        assertEquals(1, rerenders, "the session's own rerender")
    }

    @Test
    fun `fenced code is highlighted through the registry`() {
        val session = CommonMarkRendering(TestHighlighters.registry, fake.registry()).session({}, Runnable::run)

        assertTrue("""<span class="keyword">val</span>""" in session.body("```kotlin\nval x = 1\n```\n", dir, "L"))
    }

    @Test
    fun `insert draws the fences of the whole page and returns their problems, close closes the fence sessions`() {
        val session = CommonMarkRendering(TestHighlighters.lookup, fake.registry()).session({}, Runnable::run)
        val page = Jsoup.parseBodyFragment(session.body("```fake\nA\n```\n", dir, "L")).body()

        assertEquals(listOf("fake problem"), session.insert(page))
        assertEquals(listOf("drawn A"), page.select("p.drawn").map { it.text() })
        assertFalse(fake.sessions.single().closed)
        session.close()
        assertTrue(fake.sessions.single().closed)
    }

    @Test
    fun `a page loads KaTeX only with math and the assets of the fences it has, of the page last inserted`() {
        val session = CommonMarkRendering(TestHighlighters.lookup, AssetFences.registry).session({}, Runnable::run)

        fun page(markdown: String): List<String> {
            val page = Jsoup.parseBodyFragment(session.body(markdown, dir, "L")).body()
            session.insert(page)
            return session.assets().map { it.resource }
        }

        assertEquals(MathAssets.all.map { it.resource }, page("\$x\$"))
        assertEquals(MermaidAssets.all.map { it.resource }, page("```diagram\nA\n```\n"))
        assertEquals((MathAssets.all + MermaidAssets.all).map { it.resource }, page("\$x\$\n\n```diagram\nA\n```\n"))
        assertEquals(emptyList(), page("plain"))
    }
}
