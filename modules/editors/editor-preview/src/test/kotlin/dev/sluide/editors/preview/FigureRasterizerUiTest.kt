package dev.sluide.editors.preview

import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Duration
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** What Copy Image draws of a figure. Needs a display (`uiTest`). */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FigureRasterizerUiTest {
    @Start
    fun start(stage: Stage) {
        // The rasteriser draws in the root of a window that shows.
        stage.scene = Scene(StackPane(), 200.0, 100.0)
        stage.show()
    }

    private val rasterizer = WebViewFigureRasterizer()

    private fun img(src: String) = "<img src=\"${HtmlPage.escape(src)}\">"

    private fun svgSource(svg: String) =
        "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.toByteArray())

    private fun draw(
        html: String,
        kind: FigureKind,
        dark: Boolean = false,
    ) = rasterizer.rasterize(FigureContent(html, kind, dark))

    private fun BufferedImage.argb(
        x: Int,
        y: Int,
    ) = "%08x".format(getRGB(x, y))

    private fun background(dark: Boolean) = if (dark) "ff2b2b2b" else "ffffffff"

    private fun png(
        width: Int,
        height: Int,
        color: (Int) -> Int,
    ): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (x in 0 until width) for (y in 0 until height) image.setRGB(x, y, color(x))
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    @Test
    fun `a bitmap comes back at its size with its alpha, on no background`() {
        // Opaque red, half transparent blue, fully transparent.
        val bytes = png(30, 10) { x -> listOf(0xffff0000, 0x800000ff, 0x00000000)[x / 10].toInt() }
        val src = "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes)

        val image = draw(img(src), FigureKind.BITMAP, dark = true)

        assertEquals(30 to 10, image.width to image.height)
        assertEquals("ffff0000", image.argb(5, 5))
        val half = image.getRGB(15, 5)
        assertTrue(abs((half ushr 24) - 0x80) <= 1 && abs((half and 0xff) - 0xff) <= 2, image.argb(15, 5))
        assertEquals(0, half and 0xffff00, image.argb(15, 5))
        assertEquals(0, image.getRGB(25, 5) ushr 24)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `an SVG image with its own size is drawn at 200 percent on the page's colour`(dark: Boolean) {
        val image = draw(img(svgSource(HALF_RED)), FigureKind.SVG_IMAGE, dark)

        assertEquals(80 to 40, image.width to image.height)
        assertEquals("ffff0000", image.argb(20, 20))
        assertEquals(background(dark), image.argb(60, 20))
        assertEquals(background(dark), image.argb(79, 39))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `an SVG image without a size of its own is drawn at 200 percent of its view box`(dark: Boolean) {
        val svg =
            "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 50 30'>" +
                "<rect width='25' height='30' fill='red'/></svg>"

        val image = draw(img(svgSource(svg)), FigureKind.SVG_IMAGE, dark)

        assertEquals(100 to 60, image.width to image.height)
        assertEquals("ffff0000", image.argb(25, 30))
        assertEquals(background(dark), image.argb(75, 30))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `an inline drawing is drawn at 200 percent of its max width, with its styles and HTML labels`(dark: Boolean) {
        val image = draw(mermaidLike("style=\"max-width: 100px;\""), FigureKind.DRAWING, dark)

        assertEquals(200 to 100, image.width to image.height)
        // The rect, coloured by the drawing's own stylesheet, from the very corner: no margins or padding.
        assertEquals("ffff0000", image.argb(0, 0))
        assertEquals("ffff0000", image.argb(99, 99))
        // The label's box and its text.
        assertEquals("ff0000ff", image.argb(198, 2))
        val label = (100 until 200).flatMap { x -> (0 until 50).map { y -> image.argb(x, y) } }
        assertTrue(label.any { it != "ff0000ff" }, "no text in the label")
        // Nothing drawn: the page's colour, not a code block's.
        assertEquals(background(dark), image.argb(150, 90))
        assertEquals(background(dark), image.argb(199, 99))
    }

    @Test
    fun `an inline drawing without a max width takes its view box's size`() {
        val image = draw(mermaidLike(""), FigureKind.DRAWING)

        assertEquals(400 to 200, image.width to image.height)
        assertEquals("ffff0000", image.argb(199, 199))
        assertEquals("ffffffff", image.argb(300, 180))
    }

    @Test
    fun `figures larger than one tile are drawn in full`() {
        val tiled = WebViewFigureRasterizer(tile = 64)

        val drawing = tiled.rasterize(FigureContent(mermaidLike(""), FigureKind.DRAWING, false))
        val bitmap =
            tiled.rasterize(
                FigureContent(
                    img(
                        "data:image/png;base64," +
                            Base64.getEncoder().encodeToString(png(150, 100) { 0xff00ff00.toInt() }),
                    ),
                    FigureKind.BITMAP,
                    false,
                ),
            )

        assertEquals("ffff0000", drawing.argb(199, 199))
        assertEquals("ff0000ff", drawing.argb(398, 2))
        assertEquals("ffffffff", drawing.argb(399, 199))
        assertEquals("ff00ff00", bitmap.argb(149, 99))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "<svg viewBox='0 0 40 40'>$GREEN<script>$TURN_RED</script></svg>",
            "<svg viewBox='0 0 40 40' onload=\"$TURN_RED\">$GREEN</svg>",
            "<svg viewBox='0 0 40 40'>$GREEN<foreignObject width='1' height='1'>" +
                "<img xmlns='http://www.w3.org/1999/xhtml' src='data:,x' onerror=\"$TURN_RED\"></foreignObject></svg>",
            "</div></body></html><script>$TURN_RED</script><svg viewBox='0 0 40 40'>$GREEN</svg>" +
                "<script>$TURN_RED</script>",
        ],
    )
    fun `no script of an inline drawing runs`(svg: String) {
        val image = draw(svg, FigureKind.DRAWING)

        assertEquals("ff00ff00", image.argb(40, 40))
    }

    @ParameterizedTest
    @ValueSource(strings = ["</div>", "</div></div></figure></figure-null></body></html>"])
    fun `stray end tags do not take the drawing out of its place`(stray: String) {
        val image = draw("$stray<svg viewBox='0 0 40 40'>$GREEN</svg>", FigureKind.DRAWING)

        assertEquals(80 to 80, image.width to image.height)
        assertEquals("ff00ff00", image.argb(40, 40))
    }

    @Test
    fun `a drawing keeps what its wrapper gives it to inherit`() {
        val image =
            draw(
                "<div style=\"color: rgb(255,0,0)\"><svg viewBox=\"0 0 100 50\">" +
                    "<rect width=\"100\" height=\"50\" fill=\"currentColor\"/></svg></div>",
                FigureKind.DRAWING,
            )

        assertEquals("ffff0000", image.argb(100, 50))
    }

    @ParameterizedTest
    @ValueSource(strings = ["left", "right"])
    fun `a label is aligned as its wrappers say`(align: String) {
        val image =
            draw(
                "<div style=\"text-align: $align\"><div><svg viewBox=\"0 0 100 20\">" +
                    "<foreignObject width=\"100\" height=\"20\">" +
                    "<div xmlns=\"http://www.w3.org/1999/xhtml\">" +
                    "<span style=\"display: inline-block; width: 20px; height: 20px; background: #0000ff;\"></span>" +
                    "</div></foreignObject></svg></div></div>",
                FigureKind.DRAWING,
            )

        val (filled, empty) = if (align == "left") 20 to 180 else 180 to 20
        assertEquals("ff0000ff", image.argb(filled, 20))
        assertEquals("ffffffff", image.argb(empty, 20))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "position: relative",
            "transform: translate(5px, 5px)",
            "margin: 9px; padding: 9px; border: 3px solid red; background: red",
        ],
    )
    fun `a wrapper takes no room and paints nothing`(style: String) {
        // Empty on the left, where what a wrapper paints would show.
        val svg = "<svg viewBox='0 0 40 40'><rect x='20' width='20' height='40' fill='lime'/></svg>"

        val image = draw("<div style=\"$style\">$svg</div>", FigureKind.DRAWING)

        assertEquals("ffffffff", image.argb(12, 12))
        assertEquals("ff00ff00", image.argb(40, 0))
        assertEquals("ff00ff00", image.argb(79, 79))
    }

    @Test
    fun `a drawing without a view box is enlarged too`() {
        val image =
            draw("<svg width='100' height='50'><rect width='100' height='50' fill='red'/></svg>", FigureKind.DRAWING)

        assertEquals(200 to 100, image.width to image.height)
        assertEquals("ffff0000", image.argb(150, 80))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a drawing has the page's text colour`(dark: Boolean) {
        val svg = "<svg viewBox='0 0 40 40'><rect width='40' height='40' fill='currentColor'/></svg>"

        val image = draw(svg, FigureKind.DRAWING, dark)

        assertEquals(if (dark) "ffd1d7e0" else "ff1f2328", image.argb(40, 40))
    }

    @ParameterizedTest
    @ValueSource(strings = ["width='0' height='10'", "width='10' height='0'"])
    fun `a drawing without a width or height is nothing to copy`(size: String) {
        val failure = assertFailsWith<IOException> { draw("<svg $size></svg>", FigureKind.DRAWING) }

        assertEquals("nothing to copy", failure.message)
    }

    @Test
    fun `emoji and a child selector in a drawing's stylesheet survive`() {
        fun drawn(emoji: String) =
            draw(
                "<svg id='d' viewBox='0 0 40 40'><style>#d &gt; rect { fill: #0000ff; }</style>" +
                    "<rect width='40' height='20'/><text y='35'>$emoji</text></svg>",
                FigureKind.DRAWING,
            )

        val image = drawn("\uD83D\uDE80")

        assertEquals("ff0000ff", image.argb(10, 10))
        // As written in ASCII, which reaches WebKit as it is.
        assertContentEquals(drawn("&#x1F680;").pixels(), image.pixels())
    }

    private fun BufferedImage.pixels() = getRGB(0, 0, width, height, null, 0, width)

    @ParameterizedTest
    @ValueSource(
        strings = [
            "<image href='%s' width='40' height='40'/>",
            "<foreignObject width='40' height='40'>" +
                "<img xmlns='http://www.w3.org/1999/xhtml' src='%s' style='display: block'></foreignObject>",
        ],
    )
    fun `an image inside a drawing is waited for`(element: String) {
        HeldImageServer(png(40, 40) { 0xffff0000.toInt() }).use { server ->
            val svg = "<svg viewBox='0 0 40 40'>" + element.format("${server.address}/held.png") + "</svg>"
            val drawing = CompletableFuture.supplyAsync { draw(svg, FigureKind.DRAWING) }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS), "not asked for")
            // The delay under test: long enough for the snapshots of a drawing without the image to settle.
            Thread.sleep(700)
            server.release()

            assertEquals("ffff0000", drawing.get(10, TimeUnit.SECONDS).argb(40, 40))
        }
    }

    @Test
    fun `an image inside a drawing that never answers ends in the time-out`() {
        HeldImageServer().use { server ->
            val svg = "<svg viewBox='0 0 40 40'>$GREEN<image href='${server.address}/held.png'/></svg>"
            val impatient = WebViewFigureRasterizer(timeout = Duration.ofSeconds(2))

            val failure =
                assertFailsWith<IOException> {
                    impatient.rasterize(FigureContent(svg, FigureKind.DRAWING, false))
                }

            assertEquals("Timed out", failure.message)
        }
    }

    @Test
    fun `an image inside a drawing that fails does not fail the copy`() {
        val svg =
            "<svg viewBox='0 0 40 40'>$GREEN<image href='data:image/png;base64,AAAA' width='1' height='1'/></svg>"

        assertEquals("ff00ff00", draw(svg, FigureKind.DRAWING).argb(40, 40))
    }

    @Test
    fun `a source with quotes and angle brackets is drawn`() {
        val src =
            "data:image/svg+xml,<svg xmlns=\"http://www.w3.org/2000/svg\" width='10' height='10'>" +
                "<rect width='10' height='10' fill='red'/></svg>"

        val image = draw(img(src), FigureKind.SVG_IMAGE)

        assertEquals("ffff0000", image.argb(10, 10))
    }

    @ParameterizedTest
    @ValueSource(strings = ["data:image/png;base64,AAAA", ""])
    fun `a source that does not load fails with a reason`(src: String) {
        val failure = assertFailsWith<IOException> { draw(img(src), FigureKind.BITMAP) }

        assertEquals("the image could not be loaded", failure.message)
    }

    @ParameterizedTest
    @ValueSource(strings = ["BITMAP", "DRAWING"])
    fun `content without a figure is nothing to copy`(kind: FigureKind) {
        val failure = assertFailsWith<IOException> { draw("<p>text</p>", kind) }

        assertEquals("nothing to copy", failure.message)
    }

    @Test
    fun `a bitmap over the limits is refused with its size`() {
        val src = "data:image/png;base64," + Base64.getEncoder().encodeToString(png(9000, 2) { -1 })

        val failure = assertFailsWith<IOException> { draw(img(src), FigureKind.BITMAP) }

        assertEquals("too large (9000 × 2 px)", failure.message)
    }

    private fun mermaidLike(style: String) =
        "<pre class=\"mermaid\"><svg id=\"mermaid-1\" width=\"100%\" viewBox=\"0 0 200 100\" $style>" +
            "<style>#mermaid-1 .box { fill: #ff0000; }</style>\n" +
            "<rect class=\"box\" width=\"100\" height=\"100\"/>" +
            "<foreignObject x=\"100\" width=\"100\" height=\"50\">" +
            "<div xmlns=\"http://www.w3.org/1999/xhtml\" style=\"height: 100%; background: #0000ff;\">" +
            "<span style=\"font-size: 30px\">\"a\" \\ b</span></div></foreignObject></svg></pre>"

    private companion object {
        const val GREEN = "<rect width='40' height='40' fill='lime'/>"

        /** A script that turns [GREEN] red. */
        const val TURN_RED = "document.querySelector('rect').setAttribute('fill', 'red')"

        /** 40 × 20, the left half red, the right half transparent. */
        const val HALF_RED =
            "<svg xmlns='http://www.w3.org/2000/svg' width='40' height='20'>" +
                "<rect width='20' height='20' fill='red'/></svg>"
    }
}
