package dev.sluide.previews.preview

import dev.sluide.previews.TextMarks
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The frame of the preview pages: what a page loads, and in which order. */
class PreviewPageTest {
    private val style = PageAsset("/dev/sluide/previews/preview/owner.css", PageAsset.Kind.STYLE)
    private val one = PageAsset("/dev/sluide/previews/preview/owner-one.js", PageAsset.Kind.SCRIPT, "one();")
    private val two = PageAsset("/dev/sluide/previews/preview/owner-two.js", PageAsset.Kind.SCRIPT, "two();")
    private val plain = PageAsset("/dev/sluide/previews/preview/owner-two.js", PageAsset.Kind.SCRIPT)

    private fun body() = Element("body").addClass("own").also { it.appendElement("p").text("hi") }

    private val base get() = PreviewPage.STYLESHEET.text().trim()
    private val script get() = PreviewPage.SCRIPT.text().trim()

    @Test
    fun `base CSS before owner CSS, then preview_js, the text marks, the owners' scripts and their init calls`() {
        val page = Jsoup.parse(PreviewPage.render(body(), dark = true, listOf(one, style, two), textMarks = true))

        assertEquals(listOf(base, "/* owner style */"), page.select("head style").map { it.data().trim() })
        assertEquals(
            listOf(script, TextMarks.SCRIPT.trim(), "/* owner one */", "/* owner two */", "one();", "two();"),
            page.select("body script").map { it.data().trim() },
        )
        assertEquals(listOf("dark", "own"), page.body().classNames().toList())
        assertEquals("hi", page.selectFirst("body > p")?.text())
    }

    @Test
    fun `without text marks the owners' scripts follow preview_js, a script without init adds no call`() {
        val page =
            Jsoup.parse(
                PreviewPage.render(body(), dark = false, listOf(plain), title = "a <b>", extraStyles = listOf("x {}")),
            )

        assertEquals(listOf(script, "/* owner two */"), page.select("body script").map { it.data().trim() })
        assertEquals(listOf(base, "x {}"), page.select("head style").map { it.data().trim() })
        assertEquals("a <b>", page.title())
        assertEquals(listOf("own"), page.body().classNames().toList())
    }

    @Test
    fun `a standalone page takes only the owners' stylesheets, and its own script`() {
        val page =
            Jsoup.parse(PreviewPage.standalone(body(), listOf(one, style), "t.md", listOf("y {}"), "theme();"))

        assertEquals(listOf(base, "/* owner style */", "y {}"), page.select("head style").map { it.data().trim() })
        assertEquals(listOf("theme();"), page.select("script").map { it.data().trim() })
        assertEquals(listOf("standalone", "own"), page.body().classNames().toList())
        assertEquals("t.md", page.title())
    }

    @Test
    fun `a stylesheet's fonts are inlined as woff, without the woff2 and other sources`() {
        val css = readAsset(PageAsset("/dev/sluide/previews/preview/fonts.css", PageAsset.Kind.STYLE))
        val woff = Base64.getEncoder().encodeToString("WOFF".toByteArray())

        assertEquals(
            "@font-face{font-family:T;src:url(data:font/woff;base64,$woff) format(\"woff\")}\n.t{color:red}\n",
            css,
        )
    }

    @Test
    fun `a missing resource or font fails, naming it`() {
        val resource =
            assertFailsWith<IllegalStateException> { readAsset(PageAsset("/missing.css", PageAsset.Kind.STYLE)) }
        val font =
            assertFailsWith<IllegalStateException> {
                readAsset(PageAsset("/dev/sluide/previews/preview/missing-font.css", PageAsset.Kind.STYLE))
            }

        assertEquals("missing /missing.css", resource.message)
        assertEquals("missing /dev/sluide/previews/preview/fonts/Gone.woff", font.message)
    }

    @Test
    fun `asset texts are read once per resource`() {
        val reads = mutableListOf<String>()
        val texts =
            AssetTexts {
                reads += it.resource
                "text of ${it.resource}"
            }

        assertEquals("text of /a.js", texts.get(PageAsset("/a.js", PageAsset.Kind.SCRIPT)))
        assertEquals("text of /a.js", texts.get(PageAsset("/a.js", PageAsset.Kind.SCRIPT, "init();")))
        assertEquals("text of /b.css", texts.get(PageAsset("/b.css", PageAsset.Kind.STYLE)))
        assertEquals(listOf("/a.js", "/b.css"), reads)
        texts.clear()
        texts.get(PageAsset("/a.js", PageAsset.Kind.SCRIPT))
        assertEquals(listOf("/a.js", "/b.css", "/a.js"), reads, "read again after clear")
    }

    @Test
    fun `a script's text is its resource as it is`() {
        assertEquals("/* owner one */\n", readAsset(one))
        assetTexts.clear()
        assertEquals("/* owner one */\n", one.text(), "through the cache of every page")
        val script = PageAsset("/dev/sluide/previews/preview/font-text.js", PageAsset.Kind.SCRIPT)
        assertEquals("// src:url(fonts/T-Regular.woff2) format(\"woff2\")\n", readAsset(script), "no fonts inlined")
        val preview = assertNotNull(javaClass.getResource(PreviewPage.SCRIPT.resource)).readText()
        assertEquals(preview, PreviewPage.SCRIPT.text())
        assertTrue("window.sluide" in preview)
        assertFalse(preview.isEmpty())
    }
}
