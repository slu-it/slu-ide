package dev.sluide.editors.preview

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The frame of the preview pages: what a page loads, and in which order. */
class PreviewPageTest {
    private val style = PageAsset("/dev/sluide/editors/preview/owner.css", PageAsset.Kind.STYLE)
    private val one = PageAsset("/dev/sluide/editors/preview/owner-one.js", PageAsset.Kind.SCRIPT, "one();")
    private val two = PageAsset("/dev/sluide/editors/preview/owner-two.js", PageAsset.Kind.SCRIPT, "two();")
    private val plain = PageAsset("/dev/sluide/editors/preview/owner-two.js", PageAsset.Kind.SCRIPT)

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
    fun `an asset that two owners name loads once, a stylesheet with an init call is refused`() {
        val page = Jsoup.parse(PreviewPage.render(body(), dark = false, listOf(style, one, style, one)))

        assertEquals(listOf(base, "/* owner style */"), page.select("head style").map { it.data().trim() })
        assertEquals(listOf(script, "/* owner one */", "one();"), page.select("body script").map { it.data().trim() })
        val styled = PageAsset("/dev/sluide/editors/preview/owner.css", PageAsset.Kind.STYLE, "x();")
        val failure = assertFailsWith<IllegalArgumentException> { PreviewPage.render(body(), false, listOf(styled)) }
        assertEquals("a stylesheet has no init call: /dev/sluide/editors/preview/owner.css", failure.message)
        assertFailsWith<IllegalArgumentException> {
            PreviewPage.standalone(
                body(),
                listOf(styled),
                null,
                emptyList(),
                "",
            )
        }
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
    fun `a standalone page without a script has no script element`() {
        val page = Jsoup.parse(PreviewPage.standalone(body(), listOf(one, style), "t", listOf("y {}"), null))

        assertEquals(emptyList(), page.select("script").map { it.data().trim() })
        assertEquals(listOf(base, "/* owner style */", "y {}"), page.select("head style").map { it.data().trim() })
    }

    @Test
    fun `the body's attributes stay on the page's body, escaped`() {
        val body = body().attr("data-zoom-target", "a \"b\" <c>")

        val html = PreviewPage.render(body, dark = false)
        val page = Jsoup.parse(html)

        assertEquals(
            "<body class=\"own\" data-zoom-target=\"a &quot;b&quot; &lt;c&gt;\">",
            Regex("<body[^>]*>").find(html)?.value,
            "the class once",
        )
        assertEquals("a \"b\" <c>", page.body().attr("data-zoom-target"))
        assertEquals(listOf("own"), page.body().classNames().toList())
        assertEquals(1, page.select("p").size, "nothing broke out of the attribute")
    }

    @Test
    fun `the previews' stylesheet has only what every page needs`() {
        for (owned in listOf(".math", "mermaid", "plantuml", "csv", "notebook", "sluide-inputs")) {
            assertFalse(owned in PreviewPage.STYLESHEET.text(), owned)
        }
        for (owned in listOf("renderDiagrams", "renderMath", "mermaid", "plantuml", "katex")) {
            assertFalse(owned in PreviewPage.SCRIPT.text(), owned)
        }
    }

    @Test
    fun `a stylesheet's fonts are inlined as woff, without the woff2 and other sources`() {
        val css = readAsset(PageAsset("/dev/sluide/editors/preview/fonts.css", PageAsset.Kind.STYLE))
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
                readAsset(PageAsset("/dev/sluide/editors/preview/missing-font.css", PageAsset.Kind.STYLE))
            }

        assertEquals("missing /missing.css", resource.message)
        assertEquals("missing /dev/sluide/editors/preview/fonts/Gone.woff", font.message)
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
    fun `a built page is the rendered page with its body content apart, and keeps its problem`() {
        val body = body().attr("data-zoom-target", "svg")

        val built =
            PreviewPage.built(
                body,
                dark = true,
                listOf(one, style),
                textMarks = true,
                "t",
                listOf("y {}"),
                "bad",
            )

        assertEquals(PreviewPage.render(body, dark = true, listOf(one, style), true, "t", listOf("y {}")), built.html)
        assertEquals("<p>hi</p>", built.body)
        assertEquals("bad", built.problem)
        assertNull(PreviewPage.built(body, dark = false).problem, "none by default")
    }

    /** The frame of a page of [body] with the arguments of `built`, changed in the one that [change] names. */
    private fun frameOf(
        body: Element,
        change: String = "",
        dark: Boolean = false,
    ) = PreviewPage
        .built(
            when (change) {
                "class" -> body.addClass("other")
                "attribute" -> body.attr("data-x", "1")
                else -> body
            },
            dark,
            when (change) {
                "asset" -> listOf(one)
                "stylesheet" -> listOf(one, two, style)
                "init" -> listOf(one, plain)
                else -> listOf(one, two)
            },
            textMarks = change != "marks",
            title = if (change == "title") "u" else "t",
            extraStyles = if (change == "style") listOf("z {}") else listOf("y {}"),
        ).frame

    @Test
    fun `pages that differ only in their body content, theme or the order of styles and scripts have equal frames`() {
        val other = Element("body").addClass("own").also { it.appendElement("div").text("another body") }

        assertEquals(frameOf(body()), frameOf(other), "another body")
        assertEquals(frameOf(body()), frameOf(body(), dark = true), "dark")
        assertEquals(frameOf(body()), frameOf(body().addClass("dark")), "a dark class of the body's own")
        assertEquals(
            PreviewPage.built(body(), false, listOf(style, one)).frame,
            PreviewPage.built(body(), false, listOf(one, style)).frame,
            "a stylesheet before or after a script: the page has the same",
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["asset", "stylesheet", "init", "marks", "title", "style", "class", "attribute"])
    fun `a page with another frame part has another frame`(change: String) {
        assertNotEquals(frameOf(body()), frameOf(body(), change))
    }

    @Test
    fun `parts that only move to another part or kind of part make another frame`() {
        fun frame(
            classes: List<String>,
            extraStyles: List<String>,
        ) = PreviewPage
            .built(Element("body").also { body -> classes.forEach(body::addClass) }, false, extraStyles = extraStyles)
            .frame

        assertNotEquals(frame(listOf("ab", "c"), emptyList()), frame(listOf("a", "bc"), emptyList()), "within a kind")
        assertNotEquals(frame(listOf("x"), emptyList()), frame(emptyList(), listOf("x")), "to another kind")
        assertNotEquals(frame(listOf("a0:b"), emptyList()), frame(listOf("a", "b"), emptyList()), "a part like two")
    }

    @Test
    fun `a script's text is its resource as it is`() {
        assertEquals("/* owner one */\n", readAsset(one))
        // The cache of every page outlives a test and is filled by the others: read through it afresh.
        assetTexts.clear()
        assertEquals("/* owner one */\n", one.text(), "through the cache of every page")
        val script = PageAsset("/dev/sluide/editors/preview/font-text.js", PageAsset.Kind.SCRIPT)
        assertEquals("// src:url(fonts/T-Regular.woff2) format(\"woff2\")\n", readAsset(script), "no fonts inlined")
        val preview = assertNotNull(javaClass.getResource(PreviewPage.SCRIPT.resource)).readText()
        assertEquals(preview, PreviewPage.SCRIPT.text())
        assertTrue("window.sluide" in preview)
    }
}
