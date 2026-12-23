package dev.sluide.editors.preview

import dev.sluide.editors.preview.FigureSamples.DIAGRAM
import dev.sluide.editors.preview.FigureSamples.FAILED
import dev.sluide.editors.preview.FigureSamples.PENDING
import dev.sluide.editors.preview.FigureSamples.image
import dev.sluide.editors.preview.FiguresPage.Companion.ICON
import javafx.scene.Scene
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color
import javafx.scene.web.WebView
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Maximize icon of `figures.js` (ADR 0219): shown on the figure under a real pointer's events, and what a click on
 * it asks the view for. Needs a display: layout, hit testing, paint and WebKit's own mouse moves.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FigureIconUiTest {
    private lateinit var page: FiguresPage

    @Start
    fun start(stage: Stage) {
        val web = WebView()
        stage.scene = Scene(StackPane(web), 800.0, 600.0)
        stage.show()
        page = FiguresPage(web)
    }

    @ParameterizedTest
    @ValueSource(doubles = [1.0, 2.0])
    fun `the icon shows at the top right of the image under the pointer`(zoom: Double) {
        page.show("<p>Text</p><p>${image("one", 200, 100)}</p>", zoom = zoom)
        assertNull(page.icon())

        page.moveTo("#one")

        val image = page.boxOf("#one")
        page.assertIconAt(image.right, image.top)
        assertEquals("Maximize", page.script("$ICON.title"))
        assertEquals("pointer", page.script("getComputedStyle($ICON).cursor"))
    }

    @Test
    fun `the icon of a diagram is at the drawing's corner, shown only over the drawing`() {
        page.show(DIAGRAM)
        val drawing = page.boxOf("#drawing")

        page.moveTo("#drawing")
        page.assertIconAt(drawing.right, drawing.top)

        // Beside the drawing, but in its block.
        page.moveTo(drawing.right + 40, drawing.y)
        assertNull(page.icon())
    }

    @Test
    fun `the icon goes when the pointer leaves the figure, and when it leaves the page`() {
        page.show("<p id=\"text\">Text</p><p>${image("one", 200, 100)}</p>")

        page.moveTo("#one")
        assertNotNull(page.icon())
        page.moveTo("#text")
        assertNull(page.icon(), "off the figure")

        page.moveTo("#one")
        assertNotNull(page.icon())
        page.fx { page.web.fireMouseAt(MouseEvent.MOUSE_EXITED, 10.0, -1.0) }
        assertNull(page.icon(), "off the page")
        // Nothing brings it back while the pointer is away.
        page.script("sluide.figuresChanged()")
        assertNull(page.icon(), "off the page, after a change")
    }

    @Test
    fun `the icon stays as it is when the pointer moves onto it`() {
        page.show("<p>${image("one", 200, 100)}</p>")
        page.moveTo("#one")
        val icon = assertNotNull(page.icon())
        page.script(
            "window.changes = 0; new MutationObserver(function (all) { window.changes += all.length; })" +
                ".observe($ICON, { attributes: true })",
        )

        page.moveTo(icon.right - 1, icon.top + 1)
        page.moveTo(icon.x, icon.y)

        assertEquals(icon, page.icon())
        assertEquals(0, page.script("window.changes"), "never hidden or moved in between")
        page.script("sluide.figuresChanged()")
        assertEquals(icon, page.icon(), "a change elsewhere finds the figure under the icon")
    }

    @Test
    fun `the icon stays where it reaches beyond the little the viewport shows of its figure`() {
        page.show("<p>${image("tall", 200, 3000)}</p><p style=\"height: 2000px\"></p>")
        page.script("window.scrollBy(0, document.querySelector('#tall').getBoundingClientRect().bottom - 10)")
        page.settle()
        page.moveTo(100.0, 5.0)
        val icon = assertNotNull(page.icon())
        assertTrue(icon.bottom > page.boxOf("#tall").bottom + 5)

        page.moveTo(icon.x, icon.bottom - 3)

        assertEquals(icon, page.icon())
    }

    @Test
    fun `the icon is at the part of a tall or wide figure that is in the viewport`() {
        page.show(
            "<p>${image("tall", 200, 3000)}</p>" +
                "<p>${image("wide", 3000, 200, "style=\"max-width: none\"")}</p>",
        )
        page.script("window.scrollTo(0, 500)")
        page.settle()

        page.moveTo(100.0, 300.0)
        page.assertIconAt(page.boxOf("#tall").right, 0.0)

        page.script("window.scrollTo(100, 100000)")
        page.settle()
        page.moveTo(100.0, page.boxOf("#wide").y)
        page.assertIconAt(
            (page.script("document.documentElement.clientWidth") as Number).toDouble(),
            page.boxOf("#wide").top,
        )
    }

    @Test
    fun `the icon is at the part of a figure that a scrolling block around it shows`() {
        page.show(
            "<blockquote><pre id=\"block\" style=\"width: 300px\" data-figure=\"svg\">" +
                "<svg id=\"wide\" width=\"900\" height=\"100\"></svg></pre></blockquote>" +
                "<div id=\"box\" style=\"width: 300px; height: 150px; border: 5px solid; overflow: auto\">" +
                "<p><b style=\"overflow: hidden\">${image(
                    "large",
                    900,
                    900,
                    "style=\"max-width: none\"",
                )}</b></p></div>",
        )

        fun right(id: String) =
            page.boxOf("#$id").left +
                (
                    page.script(
                        "var e = document.querySelector('#$id'); e.clientLeft + e.clientWidth",
                    ) as Number
                ).toDouble()

        page.moveTo(page.boxOf("#block").x, page.boxOf("#wide").y)
        page.assertIconAt(right("block"), page.boxOf("#wide").top)

        page.script("document.querySelector('#box').scrollTo(50, 100)")
        page.settle()
        page.moveTo("#box")
        page.assertIconAt(right("box"), page.boxOf("#box").top + 5)
    }

    @Test
    fun `the icon is whole in the viewport when that shows little of the figure`() {
        page.show(
            "<p style=\"height: 1000px\"></p><p>${image("large", 3000, 900, "style=\"max-width: none\"")}</p>" +
                "<p style=\"width: 6000px; height: 1000px\"></p>",
        )

        fun height() = (page.script("document.documentElement.clientHeight") as Number).toDouble()

        page.script(
            "window.scrollBy(0, document.querySelector('#large').getBoundingClientRect().top - innerHeight + 10)",
        )
        page.settle()
        page.moveTo(100.0, height() - 2)
        val low = assertNotNull(page.icon())
        assertTrue(low.bottom <= height() && low.bottom > height() - 10, "$low in ${height()}")

        page.script("window.scrollBy(document.querySelector('#large').getBoundingClientRect().right - 10, 200)")
        page.settle()
        page.moveTo(5.0, height() - 50)
        val left = assertNotNull(page.icon())
        assertTrue(left.left >= 0 && left.left < 10, "$left")
    }

    @Test
    fun `the icon goes when the page scrolls, until the pointer moves`() {
        page.show("<p>${image("tall", 200, 3000)}</p>")
        page.moveTo(100.0, 200.0)
        assertNotNull(page.icon())
        page.script("window.moves = 0; document.addEventListener('mousemove', function () { window.moves++; })")

        page.script("window.scrollTo(0, 50)")
        // WebKit tells the page of a move of its own after a scroll, though the pointer is where it was.
        page.until { (page.script("window.moves") as Int) > 0 }
        page.settle()
        assertNull(page.icon())
        page.script("sluide.figuresChanged()")
        assertNull(page.icon(), "a change does not bring it back either")

        page.moveTo(100.0, 201.0)
        assertNotNull(page.icon())
    }

    @Test
    fun `the icon goes when the page's zoom changes, which moves its figure from under the pointer`() {
        page.show("<p>${image("one", 200, 100)}</p>")
        page.moveTo("#one")
        assertNotNull(page.icon())

        page.fx { page.web.zoom = 2.0 }

        page.until { page.icon() == null }
    }

    @Test
    fun `only a drawn figure has the icon`() {
        val broken = "<img id=\"broken\" width=\"100\" height=\"100\" src=\"data:image/png;base64,AAAA\">"
        page.show("$PENDING$FAILED<div data-figure=\"img\">$broken</div><p>${image("one", 200, 100)}</p>")

        for (other in listOf("#pending", "#failed", "#broken")) {
            page.moveTo("#one")
            assertNotNull(page.icon())
            page.moveTo(other)
            assertNull(page.icon(), other)
        }
    }

    @Test
    fun `a click on the icon asks for the figure under it and does nothing else`() {
        page.show(
            "<p>${image("first", 60, 60)}${image("small", 20, 20)}</p>" +
                "<p><a href=\"https://example.org/\">${image(
                    "linked",
                    200,
                    100,
                )}</a></p><p style=\"height: 2000px\"></p>",
        )
        page.moveTo("#linked")
        val icon = assertNotNull(page.icon())

        page.clickAt(icon.x, icon.y)

        assertEquals(listOf("maximize 2"), page.calls.toList(), "the small image counts too")
        assertEquals(0, page.script("window.scrollY"))
        assertEquals("", page.script("String(getSelection())"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["img", "no selector!"])
    fun `a mark in a drawing's label is no figure of its own under the pointer`(inner: String) {
        page.show(
            "<p>${image(
                "first",
                60,
                60,
            )}</p><pre data-figure=\"svg\"><svg id=\"drawing\" width=\"300\" height=\"200\">" +
                "<foreignObject width=\"300\" height=\"200\"><p id=\"label\" data-figure=\"$inner\">label</p>" +
                "</foreignObject></svg></pre>",
        )
        assertEquals(2, page.figures().size)
        page.moveTo("#first")

        page.moveTo("#label")

        page.assertIconAt(page.boxOf("#drawing").right, page.boxOf("#drawing").top)
        val icon = assertNotNull(page.icon())
        page.clickAt(icon.x, icon.y)
        assertEquals(listOf("maximize 1"), page.calls.toList())
    }

    @Test
    fun `a click on a linked image still opens its link`() {
        page.show("<p><a href=\"https://example.org/\">${image("linked", 200, 100)}</a></p>")

        page.boxOf("#linked").let { page.clickAt(it.x, it.y) }

        assertEquals(listOf("open https://example.org/"), page.calls.toList())
    }

    @Test
    fun `a click on the icon of a figure that is no longer drawn asks for nothing`() {
        page.show(DIAGRAM)
        page.moveTo("#drawing")
        val icon = assertNotNull(page.icon())
        page.script("document.querySelector('#drawing').remove()")

        page.clickAt(icon.x, icon.y)

        assertEquals(emptyList(), page.calls.toList())
    }

    @ParameterizedTest
    @ValueSource(strings = ["morph", "swap"])
    fun `the icon outlives an update of the page and goes with its figure`(how: String) {
        val one = "<p>${image("one", 200, 100)}</p>"
        page.show("$one<p>Text</p>")
        page.moveTo("#one")
        page.script("window.before = $ICON")

        page.update(how, "$one<p>Other text</p>")
        // New images are there a moment later, also those of a data: URI.
        page.until { page.icon() != null }
        assertEquals(true, page.script("window.before === $ICON && $ICON.parentNode === document.documentElement"))
        page.assertIconAt(page.boxOf("#one").right, page.boxOf("#one").top)

        page.update(how, "<p>${image("wider", 300, 100)}</p>")
        page.until { page.icon()?.let { it.right > page.boxOf("#wider").left + 200 } == true }
        page.assertIconAt(page.boxOf("#wider").right, page.boxOf("#wider").top)

        page.update(how, "<p>Text only</p>")
        assertNull(page.icon())
    }

    @ParameterizedTest
    @CsvSource("false, #ffffff", "false, #000000", "true, #ffffff", "true, #000000")
    fun `the icon can be seen on light and dark images in both schemes`(
        dark: Boolean,
        colour: String,
    ) {
        page.show("<p>${image("one", 200, 100, colour = colour)}</p>", dark)
        page.moveTo("#one")
        val icon = assertNotNull(page.icon())
        page.settle()

        val under = Color.web(colour)
        val pixels =
            page.fx {
                val shot = page.web.snapshot(null, null).pixelReader
                (icon.left.toInt() until icon.right.toInt()).flatMap { x ->
                    (icon.top.toInt() until icon.bottom.toInt()).map { y -> shot.getColor(x, y) }
                }
            }
        val face =
            pixels
                .groupingBy { it }
                .eachCount()
                .maxBy { it.value }
                .key
        assertTrue(
            pixels.count { contrast(it, under) > 3 } >= 20 && pixels.count { contrast(it, face) > 3 } >= 20,
            "a glyph on its face $face, one of them against $colour",
        )
        assertEquals(dark, face.brightness < 0.5, "the face is the scheme's")
    }

    private companion object {
        /** The WCAG contrast of two opaque colours. */
        fun contrast(
            a: Color,
            b: Color,
        ): Double {
            val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
            return (light + 0.05) / (dark + 0.05)
        }

        private fun luminance(colour: Color): Double {
            val (r, g, b) =
                listOf(colour.red, colour.green, colour.blue).map {
                    if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4)
                }
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
    }
}
