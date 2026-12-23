package dev.sluide.editors.preview

import javafx.concurrent.Worker
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.web.WebView
import netscape.javascript.JSObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.testfx.util.WaitForAsyncUtils
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The page of the tests of `figures.js` in [web], loaded with [FigureAssets] and the view's bridge, and the pointer over
 * it: JavaFX's events at the web view, as a real one makes them.
 */
internal class FiguresPage(
    val web: WebView,
) {
    /** What the page told the view: `maximize 2`, `open https://…`, `figuresChanged`. */
    val calls = CopyOnWriteArrayList<String>()

    /** Held here: the web view holds it only weakly. */
    private val bridge =
        PageBridge(
            openLink = { calls += "open $it" },
            nodeClicked = {},
            zoomChanged = { _, _ -> },
            problemFound = {},
            figureClicked = { calls += "maximize $it" },
            figuresUpdated = { calls += "figuresChanged" },
        )

    fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    fun script(code: String): Any? = fx { web.engine.executeScript(code) }

    fun until(condition: () -> Boolean) = WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { condition() }

    fun body(html: String): Element = Jsoup.parseBodyFragment(html).body()

    /** Shows the page of the body [html], loaded and with the view's bridge, at [zoom]. */
    fun show(
        html: String,
        dark: Boolean = false,
        zoom: Double = 1.0,
        assets: List<PageAsset> = FigureAssets.all,
    ) {
        script("window.earlier = true")
        fx {
            web.zoom = zoom
            web.engine.loadPage(PreviewPage.built(body(html), dark, assets).html)
        }
        until {
            fx { web.engine.loadWorker.state == Worker.State.SUCCEEDED } &&
                script("!window.earlier && !!window.sluide") == true
        }
        fx { (web.engine.executeScript("window") as JSObject).setMember("sluideBridge", bridge) }
        settle()
        calls.clear()
    }

    /** Waits for a few frames, so that the page has had its scroll events and WebKit's own mouse move after them. */
    fun settle() {
        script("window.frames = 0; (function f() { if (++window.frames < 5) requestAnimationFrame(f); })()")
        until { script("window.frames") == 5 }
    }

    fun morph(html: String) = update("morph", html)

    fun update(
        how: String,
        html: String,
    ) = fx { (web.engine.executeScript("window.sluide") as JSObject).call(how, html) }

    fun figures(): List<PageFigure> = fx { web.engine.figures() }

    fun states(): List<FigureState> = figures().map { it.state }

    fun content(index: Int): FigureContent? = fx { web.engine.figure(index) }

    data class Box(
        val left: Double,
        val top: Double,
        val right: Double,
        val bottom: Double,
    ) {
        val x get() = (left + right) / 2
        val y get() = (top + bottom) / 2
    }

    /** The place of what the expression [element] gives, in the viewport's CSS pixels. */
    fun box(element: String): Box {
        val sides =
            script(
                "(function (r) { return [r.left, r.top, r.right, r.bottom].join(); })($element.getBoundingClientRect())",
            )
        val (left, top, right, bottom) = (sides as String).split(',').map { it.toDouble() }
        return Box(left, top, right, bottom)
    }

    fun boxOf(selector: String) = box("document.querySelector('$selector')")

    /** The icon's place, `null` while it does not show. */
    fun icon(): Box? = if (script("!!$ICON && getComputedStyle($ICON).display !== 'none'") == true) box(ICON) else null

    /** Moves the pointer to ([x], [y]) in CSS pixels of the viewport. */
    fun moveTo(
        x: Double,
        y: Double,
    ) = fx { web.fireMouseAt(MouseEvent.MOUSE_MOVED, x * web.zoom, y * web.zoom) }

    fun moveTo(selector: String) = boxOf(selector).let { moveTo(it.x, it.y) }

    /** Presses, releases and clicks [button] at ([x], [y]) in CSS pixels of the viewport, the pointer already there. */
    fun clickAt(
        x: Double,
        y: Double,
        button: MouseButton = MouseButton.PRIMARY,
    ) {
        moveTo(x, y)
        fx {
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                web.fireMouseAt(type, x * web.zoom, y * web.zoom, button, clickCount = 1)
            }
        }
    }

    /** Asserts that the icon is at the top right of the corner ([right], [top]), a little inside it. */
    fun assertIconAt(
        right: Double,
        top: Double,
    ) {
        val icon = assertNotNull(icon(), "the icon shows")
        assertEquals(right - GAP, icon.right, 0.6, "right")
        assertEquals(top + GAP, icon.top, 0.6, "top")
        assertEquals(SIZE, icon.right - icon.left, 0.6, "width")
        assertEquals(SIZE, icon.bottom - icon.top, 0.6, "height")
    }

    companion object {
        /** The icon's element, wherever a page has it. */
        const val ICON = "document.querySelector('.figure-maximize')"

        /** The icon's size and its distance from the figure's corner, in CSS pixels. */
        const val SIZE = 24.0
        const val GAP = 6.0
    }
}

/** What the test pages of `figures.js` are made of. */
internal object FigureSamples {
    /** A diagram not drawn yet: its source. */
    const val PENDING = "<pre id=\"pending\" data-figure=\"svg\" data-source=\"graph LR\">graph LR</pre>"

    /** A diagram that failed, its block being the error. */
    const val FAILED = "<pre id=\"failed\" data-figure=\"img\" data-figure-failed=\"pre\">Line 1: no</pre>"

    /** A drawn diagram, narrower than its block. */
    const val DIAGRAM =
        "<pre data-figure=\"svg\" data-source=\"a\"><svg id=\"drawing\" width=\"200\" height=\"100\">" +
            "<rect width=\"9\" height=\"9\"></rect></svg></pre>"

    /** A diagram with a drawing per colour scheme, one of them hidden by the page's stylesheet. */
    val VARIANTS =
        "<style>body:not(.dark) #dark, body.dark #light { display: none; }</style>" +
            "<div data-figure=\"img\">${image("light", 100, 80)}${image("dark", 101, 80)}</div>"

    fun svgUri(attributes: String) =
        "data:image/svg+xml;base64," +
            Base64.getEncoder().encodeToString(
                "<svg xmlns=\"http://www.w3.org/2000/svg\" $attributes><rect width=\"9\" height=\"9\"/></svg>"
                    .toByteArray(),
            )

    /** A drawing as the page of a document gives it, [inner] in an `<svg>` with [attributes]. */
    fun drawing(
        attributes: String,
        inner: String = "<rect width=\"100%\" height=\"100%\" fill=\"red\"></rect>",
        dark: Boolean = false,
    ) = FigureContent("<div style=\"color:rgb(1, 2, 3)\"><svg $attributes>$inner</svg></div>", FigureKind.DRAWING, dark)

    /** An image of [width] x [height]: [first] at the top left, blue at the bottom right, else grey. */
    fun corners(
        width: Int,
        height: Int,
        first: String = "red",
    ): FigureContent {
        val svg =
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"$width\" height=\"$height\">" +
                "<rect width=\"$width\" height=\"$height\" fill=\"#888888\"/>" +
                "<rect width=\"200\" height=\"200\" fill=\"$first\"/>" +
                "<rect x=\"${width - 200}\" y=\"${height - 200}\" width=\"200\" height=\"200\" fill=\"blue\"/></svg>"
        val data = Base64.getEncoder().encodeToString(svg.toByteArray())
        return FigureContent("<img alt=\"\" src=\"data:image/svg+xml;base64,$data\">", FigureKind.SVG_IMAGE, false)
    }

    /** A bitmap of 3 x 2. */
    val PNG_3X2: ByteArray =
        ByteArrayOutputStream()
            .also {
                ImageIO.write(
                    BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB),
                    "png",
                    it,
                )
            }.toByteArray()

    /** An image [id] of the size [width] x [height], all [colour]. */
    fun image(
        id: String,
        width: Int,
        height: Int,
        more: String = "",
        colour: String = "#888888",
    ): String {
        val attributes = "width=\"$width\" height=\"$height\" style=\"background: $colour\""
        return "<img id=\"$id\" $more src=\"${svgUri(attributes)}\">"
    }
}
