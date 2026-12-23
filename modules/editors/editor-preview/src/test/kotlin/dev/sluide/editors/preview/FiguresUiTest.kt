package dev.sluide.editors.preview

import com.sun.net.httpserver.HttpServer
import dev.sluide.editors.preview.FigureSamples.DIAGRAM
import dev.sluide.editors.preview.FigureSamples.FAILED
import dev.sluide.editors.preview.FigureSamples.PENDING
import dev.sluide.editors.preview.FigureSamples.VARIANTS
import dev.sluide.editors.preview.FigureSamples.image
import dev.sluide.editors.preview.FigureSamples.svgUri
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.stage.Stage
import netscape.javascript.JSObject
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What `figures.js` says of a page's figures (ADR 0219): their list with states and ids, and their content. Needs a
 * display: what is rendered, loaded and laid out is WebKit's to say.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FiguresUiTest {
    private lateinit var page: FiguresPage

    @Start
    fun start(stage: Stage) {
        val web = WebView()
        stage.scene = Scene(StackPane(web), 800.0, 600.0)
        stage.show()
        page = FiguresPage(web)
    }

    // The page's list of figures

    @ParameterizedTest
    @CsvSource("0.67", "1.0", "1.1", "2.0")
    fun `an image is hidden below 48 pixels in either direction, whatever the page's zoom`(zoom: Double) {
        page.show(
            "<p>${image("a", 47, 100)}${image("b", 100, 47)}${image("c", 48, 48)}${image("d", 47, 47)}</p>",
            zoom = zoom,
        )

        assertEquals(
            listOf(FigureState.HIDDEN, FigureState.HIDDEN, FigureState.DRAWN, FigureState.HIDDEN),
            page.states(),
        )
        for (small in listOf("#a", "#b", "#d")) {
            page.moveTo(small)
            assertNull(page.icon(), small)
        }
        page.moveTo("#c")
        assertNotNull(page.icon())
    }

    @Test
    fun `an image counts with the size it is shown in, a diagram whatever its size`() {
        page.show(
            "<p>${image(
                "shrunk",
                400,
                400,
                "style=\"width: 40px\"",
            )}${image("grown", 16, 16, "style=\"width: 60px\"")}</p>" +
                "<div data-figure=\"img\">${image("diagram", 16, 16)}</div>",
        )

        assertEquals(listOf(FigureState.HIDDEN, FigureState.DRAWN, FigureState.DRAWN), page.states())
        page.moveTo("#diagram")
        assertNotNull(page.icon())
    }

    @Test
    fun `what is in the document but not rendered is hidden, its variants are no figures of their own`() {
        page.show(
            "<details><summary>More</summary>${image("folded", 100, 100)}$DIAGRAM</details>" +
                "<p>${image("hidden", 100, 100, "style=\"display: none\"")}</p>" +
                "<div style=\"display: none\"><div data-figure=\"img\">${image("inner", 100, 100)}</div></div>" +
                VARIANTS,
        )
        assertEquals(List(4) { FigureState.HIDDEN } + FigureState.DRAWN, page.states())
        assertEquals(listOf(null, null, null, null), (0..3).map { page.content(it) })

        page.script("document.querySelector('details').open = true")

        assertEquals(
            listOf(
                FigureState.DRAWN,
                FigureState.DRAWN,
                FigureState.HIDDEN,
                FigureState.HIDDEN,
                FigureState.DRAWN,
            ),
            page.states(),
        )
    }

    @Test
    fun `an image that could not be loaded failed, whatever its size`() {
        page.show("<p>$BROKEN<img src=\"data:image/png;base64,AAAA\"><img></p>")

        assertEquals(List(3) { FigureState.FAILED }, page.states())
    }

    @Test
    fun `not rendered wins over every other state, not loaded and failed over a small size`() {
        HeldImageServer().use { held ->
            page.show("<p></p>")
            val small = held.image.replace("<img", "<img width=\"9\" height=\"9\"")
            page.morph(
                "$small<details><summary>More</summary>${held.image}$BROKEN$PENDING$FAILED</details>" +
                    BROKEN.replace("100", "9"),
            )

            assertEquals(
                listOf(FigureState.PENDING) + List(4) { FigureState.HIDDEN } + FigureState.FAILED,
                page.states(),
            )
        }
    }

    @Test
    fun `a figure that a fold hides is told to the view`() {
        page.show("<details open><summary>More</summary>${image("folded", 100, 100)}</details>")

        page.script("document.querySelector('details').open = false")

        page.until { page.calls.toList() == listOf("figuresChanged") }
        assertEquals(listOf(FigureState.HIDDEN), page.states())
    }

    @Test
    fun `an image that a narrower view shrinks is told to the view`() {
        page.show("<p>${image("one", 400, 400, "style=\"width: 10%\"")}</p>")
        assertEquals(listOf(FigureState.DRAWN), page.states())

        page.fx { page.web.maxWidth = 300.0 }

        page.until { "figuresChanged" in page.calls }
        assertEquals(listOf(FigureState.HIDDEN), page.states())
    }

    @Test
    fun `an SVG without a size of its own is a figure like others`() {
        val svgs = listOf("viewBox=\"0 0 100 60\"", "", "width=\"100%\" height=\"100%\"")
        page.show(svgs.joinToString("") { "<p><img src=\"${svgUri(it)}\"></p>" })

        assertEquals(List(3) { FigureState.DRAWN }, page.states())
    }

    @Test
    fun `the figures are in document order, a diagram's images are not figures of their own`() {
        page.show("<p>${image("one", 100, 100)}</p>$PENDING$DIAGRAM$FAILED$VARIANTS")

        assertEquals(
            listOf(
                FigureState.DRAWN,
                FigureState.PENDING,
                FigureState.DRAWN,
                FigureState.FAILED,
                FigureState.DRAWN,
            ),
            page.states(),
        )
    }

    @Test
    fun `a block failed when its error is in it, even beside a drawing, or is the block itself`() {
        val attributes = "data-figure=\"svg\" data-figure-failed=\".error\""
        page.show(
            "<div $attributes><svg width=\"60\" height=\"60\"></svg><p class=\"error\">No</p></div>" +
                "<pre class=\"error\" $attributes>No</pre>" +
                "<div $attributes><svg width=\"60\" height=\"60\"></svg></div>",
        )

        assertEquals(listOf(FigureState.FAILED, FigureState.FAILED, FigureState.DRAWN), page.states())
    }

    @Test
    fun `an image is pending until it is there, a diagram's that cannot be loaded failed`() {
        HeldImageServer().use { held ->
            page.show("<p></p>")
            page.morph("<p>${held.image}</p><div data-figure=\"img\">${held.image}</div>")
            assertEquals(listOf(FigureState.PENDING, FigureState.PENDING), page.states())

            page.calls.clear()
            held.release()
            page.until { page.states() != listOf(FigureState.PENDING, FigureState.PENDING) }

            assertEquals(listOf(FigureState.FAILED, FigureState.FAILED), page.states())
            page.until { "figuresChanged" in page.calls }
        }
    }

    @Test
    fun `an image that loads after the page is told to the view`() {
        page.show("<p></p>")

        page.morph("<p>${image("late", 100, 100)}</p>")

        page.until { page.calls.toList() == listOf("figuresChanged") }
        assertEquals(listOf(FigureState.DRAWN), page.states())
    }

    @Test
    fun `a change of the figures is told to the view only if it listens`() {
        page.show("<p>${image("one", 100, 100)}</p>")

        page.script("sluide.figuresChanged()")
        assertEquals(listOf("figuresChanged"), page.calls.toList())

        page.script("window.sluideBridge = {}; sluide.figuresChanged()")
        page.script("window.sluideBridge = undefined; sluide.figuresChanged()")
        assertEquals(1, page.calls.size)
    }

    // Ids

    @Test
    fun `an id is the source's, wherever it is and however it is shown`() {
        page.show("<p>${image("a", 100, 100)}</p><p>${image("b", 100, 100)}</p><p>${image("c", 100, 101)}</p>")
        val (a, b, c) = page.figures().map { it.id }
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertTrue(listOf(a, c).all { it.length in 1..40 }, "no source: $a")

        page.morph("<h1>Title</h1><p>${image("c", 100, 101)}</p><p>${image("a", 100, 100)}</p>")
        assertEquals(listOf(c, a), page.figures().map { it.id })
    }

    @Test
    fun `an id tells sources apart that differ in one character anywhere`() {
        val long = "x".repeat(5000)
        val sources = listOf("a$long$long", "$long${"a"}$long", "$long${long}a", "$long$long", "$long${long}b")
        page.show(sources.joinToString("") { "<pre data-figure=\"svg\" data-source=\"$it\">$it</pre>" })

        assertEquals(
            sources.size,
            page
                .figures()
                .map { it.id }
                .toSet()
                .size,
        )
    }

    @Test
    fun `a diagram's id stays with its source through drawing and theme, and changes with an edit`() {
        page.show("$PENDING$VARIANTS")
        val (pending, variants) = page.figures().map { it.id }

        page.script("document.querySelector('#pending').innerHTML = '<svg width=\"60\" height=\"60\"></svg>'")
        page.script("sluide.setDark(true)")
        assertEquals("none", page.script("getComputedStyle(document.querySelector('#light')).display"))
        assertEquals(listOf(pending, variants), page.figures().map { it.id })
        assertEquals(listOf(FigureState.DRAWN, FigureState.DRAWN), page.states())

        page.script("document.querySelector('#pending').setAttribute('data-source', 'graph TD')")
        page.script("document.querySelector('#light').src = '${svgUri("width=\"9\" height=\"9\"")}'")
        val edited = page.figures().map { it.id }
        assertNotEquals(pending, edited[0])
        assertNotEquals(variants, edited[1])
    }

    @Test
    fun `diagrams without a source or image are told apart by their text`() {
        page.show("""<pre data-figure="img" data-figure-failed="pre">One</pre><pre data-figure="img">Two</pre>""")

        assertEquals(
            2,
            page
                .figures()
                .map { it.id }
                .toSet()
                .size,
        )
    }

    @Test
    fun `a source is read once for its id while it is on the page`() {
        val source = "x".repeat(1000)
        val diagram = "<pre data-figure=\"svg\" data-source=\"$source\">x</pre>"
        page.show(diagram)
        page.script(
            "window.reads = 0; var at = String.prototype.charCodeAt;" +
                " String.prototype.charCodeAt = function (i) { window.reads++; return at.call(this, i); };",
        )

        val id = page.figures().single().id
        assertEquals(1000, page.script("window.reads"))
        assertEquals(id, page.figures().single().id)
        page.script("document.body.style.display = 'none'")
        assertEquals(listOf(PageFigure(id, FigureState.HIDDEN)), page.figures())
        page.script("document.body.style.display = ''")
        assertEquals(id, page.figures().single().id)
        assertEquals(1000, page.script("window.reads"), "remembered, also while it is not shown")

        page.morph("<p></p>")
        page.figures()
        page.morph(diagram)
        assertEquals(id, page.figures().single().id)
        assertEquals(2000, page.script("window.reads"), "forgotten with the page's last figure of it")
    }

    // Content

    @Test
    fun `the content of an image is a fresh image of its source alone`() {
        val png = page.script("document.createElement('canvas').toDataURL()") as String
        page.show(
            "<p><a href=\"#x\"><img id=\"one\" class=\"c\" width=\"100\" height=\"100\" alt=\"A\" title=\"T\" src=\"$png\"></a></p>",
        )

        val content = assertNotNull(page.content(0))

        assertEquals("<img alt=\"\" src=\"$png\">", content.html)
        assertEquals(FigureKind.BITMAP, content.kind)
        assertEquals(false, content.dark)
    }

    @Test
    fun `a source with quotes and markup stays in its attribute`() {
        val hostile =
            "data:image/svg+xml,<svg xmlns='http://www.w3.org/2000/svg' width='99' height='99'>" +
                "<desc>\"><img src=x onerror=alert(1)>&amp;</desc></svg>"
        page.show("<p id=\"place\"></p>")
        page.fx {
            val place = page.web.engine.executeScript("document.querySelector('#place')") as JSObject
            place.call("appendChild", page.web.engine.executeScript("window.late = new Image()"))
            (page.web.engine.executeScript("window.late") as JSObject).setMember("src", hostile)
        }
        page.until { page.states() == listOf(FigureState.DRAWN) }

        val content = assertNotNull(page.content(0))

        val image = page.body(content.html).children().single()
        assertEquals("img", image.normalName())
        assertEquals(hostile, image.attr("src"))
        assertEquals(setOf("src", "alt"), image.attributes().map { it.key }.toSet())
        assertEquals(FigureKind.SVG_IMAGE, content.kind)
    }

    @Test
    fun `the kind of an image is told by its type or its path's ending`() {
        SvgServer().use { server ->
            val sources =
                listOf(
                    svgUri("width=\"60\" height=\"60\"") to FigureKind.SVG_IMAGE,
                    "${server.address}/a.svg" to FigureKind.SVG_IMAGE,
                    "${server.address}/a.SVG?x=1#y" to FigureKind.SVG_IMAGE,
                    "${server.address}/a?b=.svg" to FigureKind.BITMAP,
                )
            page.show(sources.joinToString("") { (source, _) -> "<p><img src=\"$source\"></p>" })

            assertEquals(sources.map { it.second }, sources.indices.map { page.content(it)?.kind })
        }
    }

    @Test
    fun `the content of a diagram is the variant that shows, with the page's scheme`() {
        page.show(VARIANTS)
        val light = page.script("document.querySelector('#light').src") as String
        val dark = page.script("document.querySelector('#dark').src") as String
        assertNotEquals(light, dark)

        assertEquals("<img alt=\"\" src=\"$light\">", page.content(0)?.html)
        assertEquals(false, page.content(0)?.dark)

        page.script("sluide.setDark(true)")
        assertEquals("<img alt=\"\" src=\"$dark\">", page.content(0)?.html)
        assertEquals(true, page.content(0)?.dark)
    }

    @ParameterizedTest
    @ValueSource(doubles = [1.0, 1.3])
    fun `the content of an inline drawing alone lays out as in the document, which stays as it is`(zoom: Double) {
        // As Mermaid's: labels in paragraphs of <foreignObject>s, sized by the page's rules, and its own stylesheet.
        val drawing =
            "<svg id=\"drawing\" width=\"400\" height=\"300\"><style>#drawing .own { font-style: italic; }</style>" +
                "<rect width=\"2em\" height=\"1em\"></rect>" +
                "<text y=\"40\">plain <tspan class=\"own\">text</tspan></text>" +
                "<foreignObject width=\"300\" height=\"200\"><div style=\"display: table-cell; max-width: 200px\">" +
                "<span class=\"own\"><p>two  words, <code>code</code> and more of them than fit</p><p>end</p></span>" +
                "<ul><li>item</li></ul></div></foreignObject></svg>"
        page.show("<style>$PAGE_STYLE</style><pre data-figure=\"svg\">$drawing</pre>", dark = true, zoom = zoom)
        val document = page.script("document.body.innerHTML")
        val before = page.script(LAYOUT) as String

        val content = assertNotNull(page.content(0))
        assertEquals(FigureKind.DRAWING, content.kind)
        assertEquals(true, content.dark)
        assertEquals(document, page.script("document.body.innerHTML"))
        // Into a page of its own, as the maximized view does.
        page.show("<p></p>", dark = true, zoom = zoom)
        page.update("swap", content.html)

        assertEquals(1, page.script("document.querySelectorAll('div > svg#drawing').length"))
        val after = (page.script(LAYOUT) as String).lines()
        val differences = before.lines().zip(after).filter { (inDocument, alone) -> inDocument != alone }
        assertEquals(emptyList(), differences)
        assertTrue(after.size > 1000 && after.size == before.lines().size, "every element's properties: ${after.size}")
    }

    @Test
    fun `an unchanged drawing has the same content at any zoom and width of the view`() {
        // As Mermaid's: labels with sizes of their own. 12.75 * 1.45 = 18.4875, a tie when rounded to three digits.
        page.show(
            "<style>pre { font-size: 12.75px; line-height: 1.45; } svg * { font-size: 12.75px; line-height: 1.45; }" +
                " p { margin: 0.7em 1.1em; max-width: 33.3em; border: 1px solid; }</style>" +
                "<pre data-figure=\"svg\"><svg width=\"100%\" viewBox=\"0 0 400 200\"><text>text</text>" +
                "<foreignObject width=\"300\" height=\"100\"><p>two words</p></foreignObject></svg></pre>",
        )
        val content = assertNotNull(page.content(0)).html

        for (zoom in listOf(1.3, 0.67, 1.7, 1.0)) {
            page.fx {
                page.web.zoom = zoom
                page.web.maxWidth = 500 * zoom
            }
            page.settle()
            assertEquals(content, page.content(0)?.html, "at $zoom")
        }
    }

    @Test
    fun `there is no content of what is not drawn or not there`() {
        val broken = "<div data-figure=\"img\"><img src=\"data:image/png;base64,AAAA\"></div>"
        page.show("$PENDING$FAILED$broken<p>${image("one", 100, 100)}</p>")
        assertEquals(
            listOf(FigureState.PENDING, FigureState.FAILED, FigureState.FAILED, FigureState.DRAWN),
            page.states(),
        )

        assertEquals(List(5) { null }, listOf(-1, 0, 1, 2, 4).map { page.content(it) })
        assertNotNull(page.content(3))
    }

    @Test
    fun `a page without the script, or with one of its own, has no figures`() {
        page.show("<p>${image("one", 100, 100)}</p>", assets = emptyList())
        assertEquals(emptyList(), page.figures())
        assertNull(page.content(0))

        page.script("sluide.figures = { list: function () { throw 'no'; }, content: function () { throw 'no'; } }")
        assertEquals(emptyList(), page.figures())
        assertNull(page.content(0))
    }

    /** A local server that answers every path with an SVG image. */
    private class SvgServer : AutoCloseable {
        private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        val address = "http://127.0.0.1:${http.address.port}"

        init {
            http.createContext("/") { exchange ->
                val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"60\" height=\"60\"/>".toByteArray()
                exchange.responseHeaders.add("Content-Type", "image/svg+xml")
                exchange.sendResponseHeaders(200, svg.size.toLong())
                exchange.responseBody.use { it.write(svg) }
            }
            http.start()
        }

        override fun close() = http.stop(0)
    }

    private companion object {
        /** An image that cannot be loaded. */
        const val BROKEN = "<img width=\"100\" height=\"100\" src=\"data:image/png;base64,AAAA\">"

        /** What a document's own stylesheet can set for the labels of a drawing, itself or on what is around it. */
        const val PAGE_STYLE =
            "* { box-sizing: border-box; }" +
                " body { letter-spacing: 1px; word-spacing: 3px; text-rendering: optimizeLegibility; }" +
                " pre { font-size: 19px; }" +
                " text { letter-spacing: 2px; font-size: 15px; }" +
                // A name that would end the copy's stylesheet if it were written as it is.
                " li { font-family: '<\\/style><i>', serif; }" +
                " p { font-size: 17px; line-height: 1.6; margin: 3px; padding: 2px; text-align: right; }" +
                " code { border: 2px solid #ff0000; border-radius: 0; background: #ffff00; vertical-align: 2px; }" +
                " ul { list-style-type: square; margin: 1px 0 0 1px; padding: 0 0 0 30px; }"

        /**
         * Every computed property and the place of each element of the drawing, one per line; of the SVG elements only
         * those that matter to them. The place of a label in a `<foreignObject>` is that in it, as WebKit gives the
         * place in the page wrong at another zoom than 100%. The numbers have two digits, as the later ones are noise.
         */
        const val LAYOUT =
            "(function () { var svg = document.querySelector('#drawing');" +
                " var inner = svg.querySelectorAll('rect, text, tspan, foreignObject, foreignObject *');" +
                " return [svg].concat(Array.from(inner)).map(function (e, i) {" +
                " var style = getComputedStyle(e); var box = e.getBoundingClientRect();" +
                " var at = (e.closest('foreignObject') || svg).getBoundingClientRect();" +
                " var name = i + ' ' + e.tagName;" +
                " return Array.from(style)" +
                ".filter(function (key) { return e.matches('svg, rect') ? /^font/.test(key) :" +
                " e instanceof HTMLElement || !/^(box-sizing|line-height)$/.test(key); })" +
                ".map(function (key) { return name + ' ' + key + ' ' + style.getPropertyValue(key); })" +
                ".concat([name + ' at ' + [box.left - at.left, box.top - at.top," +
                " box.width, box.height].join()])" +
                ".join('\\n'); }).join('\\n').replace(/\\d+\\.\\d+/g, function (n) { return (+n).toFixed(2); }); })()"
    }
}
