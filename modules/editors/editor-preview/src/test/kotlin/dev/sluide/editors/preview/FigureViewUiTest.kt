package dev.sluide.editors.preview

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.preview.FigureSamples.PNG_3X2
import dev.sluide.editors.preview.FigureSamples.corners
import dev.sluide.editors.preview.FigureSamples.drawing
import dev.sluide.editors.preview.FigureSamples.svgUri
import dev.sluide.editors.preview.OpenFigureView.Companion.FIGURE
import javafx.event.Event
import javafx.event.EventHandler
import javafx.event.EventType
import javafx.geometry.Bounds
import javafx.geometry.Insets
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.BorderPane
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.scene.paint.Color
import javafx.scene.web.WebView
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The maximized view of one figure (ADR 0219), without a document. Needs a display: its page is WebKit's (sizes, scroll,
 * paint, real mouse events), its bar and keys need a scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FigureViewUiTest {
    private val container = StackPane()
    private lateinit var stage: Stage
    private lateinit var opened: OpenFigureView
    private val view get() = opened.view
    private val page get() = opened.page
    private val calls get() = opened.calls

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(container, WIDTH, HEIGHT)
        // The stage is another test's too, which may have changed its size.
        stage.sizeToScene()
        stage.show()
    }

    /** Opens a view that shows [content], its page done. */
    private fun open(
        content: FigureContent,
        copies: Boolean = true,
    ) {
        opened = OpenFigureView(container, content, copies)
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun image(
        attributes: String,
        kind: FigureKind = FigureKind.SVG_IMAGE,
        dark: Boolean = false,
    ) = FigureContent("<img alt=\"\" src=\"${svgUri(attributes)}\">", kind, dark)

    /** An image of 2000 x 1000: red at the top left, blue at the bottom right, else grey. */
    private val large = corners(2000, 1000)

    private fun number(code: String) = (page.script(code) as Number).toDouble()

    /** The width at 100% that the page has for the shown figure. */
    private fun naturalWidth() = number("parseFloat($FIGURE.getAttribute('data-width'))")

    private fun box() = page.box(FIGURE)

    private fun width() = box().let { it.right - it.left }

    private fun height() = box().let { it.bottom - it.top }

    private fun colour(
        x: Double,
        y: Double,
    ): Color =
        fx {
            view.webView
                .snapshot(null, null)
                .pixelReader
                .getColor(x.toInt(), y.toInt())
        }

    private fun awaitColour(
        expected: Color,
        x: Double,
        y: Double,
    ) {
        runCatching { page.until { colour(x, y) == expected } }
        assertEquals(expected, colour(x, y), "at $x, $y")
    }

    /** Asserts that the red corner shows at the figure's top left and the blue one at its bottom right. */
    private fun assertCornersPainted() {
        val box = box()
        awaitColour(Color.RED, box.left + 3, box.top + 3)
        awaitColour(Color.BLUE, box.right - 3, box.bottom - 3)
    }

    private fun mouse(
        type: EventType<MouseEvent>,
        x: Double,
        y: Double,
    ) = fx {
        val button = if (type == MouseEvent.MOUSE_MOVED) MouseButton.NONE else MouseButton.PRIMARY
        view.webView.fireMouseAt(type, x, y, button, clickCount = 1)
    }

    /** Presses at the first of [points], drags over the others and releases at the last, as a pointer does. */
    private fun drag(vararg points: Pair<Double, Double>) {
        points.first().let { (x, y) ->
            mouse(MouseEvent.MOUSE_MOVED, x, y)
            mouse(MouseEvent.MOUSE_PRESSED, x, y)
        }
        points.drop(1).forEach { (x, y) -> mouse(MouseEvent.MOUSE_DRAGGED, x, y) }
        points.last().let { (x, y) ->
            mouse(MouseEvent.MOUSE_RELEASED, x, y)
            mouse(MouseEvent.MOUSE_CLICKED, x, y)
        }
    }

    private fun scroll() = number("window.scrollX") to number("window.scrollY")

    private fun fire(
        target: Node,
        event: Event,
    ): Boolean {
        var reached = false
        fx {
            val handler = EventHandler<KeyEvent> { reached = true }
            container.addEventHandler(KeyEvent.KEY_PRESSED, handler)
            Event.fireEvent(target, event)
            container.removeEventHandler(KeyEvent.KEY_PRESSED, handler)
        }
        return !reached
    }

    @Test
    fun `a large figure opens fitted and centred, whole`() {
        open(large)

        assertEquals(number("innerWidth") - 32, width(), 1.0)
        assertEquals(width() / 2, height(), 1.0)
        assertEquals(number("innerWidth") / 2, box().x, 1.0)
        assertEquals(number("innerHeight") / 2, box().y, 1.0)
        assertTrue(fx { view.zoom.fit })
        assertEquals(width() / 2000, fx { view.zoom.scale }, 1e-3)
        assertCornersPainted()
    }

    @Test
    fun `a small figure opens at its size`() {
        open(image("width=\"100\" height=\"60\""))

        assertEquals(100.0 to 60.0, width() to height())
        assertEquals(number("innerWidth") / 2, box().x, 1.0)
        assertEquals("100%", fx { view.zoom.level.text })
        assertTrue(fx { view.zoom.fit })
    }

    @Test
    fun `a fitted figure stays fitted when the view changes its size`(robot: FxRobot) {
        open(large)
        robot.interact { stage.width -= 200 }
        page.until { number("innerWidth") < 450 }
        page.settle()

        assertEquals(number("innerWidth") - 32, width(), 1.0)
    }

    @Test
    fun `at 100 percent the figure scrolls to every edge`() {
        open(large)
        fx { view.zoom.actualSize() }
        assertEquals(2000.0 to 1000.0, width() to height())

        page.script("window.scrollTo(0, 0)")
        assertEquals(16.0 to 16.0, box().let { it.left to it.top })
        awaitColour(Color.RED, 20.0, 20.0)

        page.script("window.scrollTo(100000, 100000)")
        assertEquals(number("innerWidth") - 16, box().right, 0.5)
        assertEquals(number("innerHeight") - 16, box().bottom, 0.5)
        awaitColour(Color.BLUE, number("innerWidth") - 20, number("innerHeight") - 20)
    }

    @Test
    fun `dragging pans both ways and does not zoom`() {
        open(large)
        fx { view.zoom.actualSize() }
        page.script("window.scrollTo(500, 300)")

        drag(300.0 to 200.0, 290.0 to 195.0, 250.0 to 180.0)
        assertEquals(550.0 to 320.0, scroll())
        drag(300.0 to 200.0, 310.0 to 205.0, 400.0 to 290.0)
        assertEquals(450.0 to 230.0, scroll())

        assertEquals(2000.0, width(), "still at 100%")
        assertFalse(fx { view.zoom.fit })
    }

    @Test
    fun `a drag that leaves the view goes on and ends there`() {
        open(large)
        fx { view.zoom.actualSize() }
        page.script("window.scrollTo(500, 300)")

        drag(100.0 to 200.0, 50.0 to 200.0, -300.0 to 200.0)
        assertEquals(900.0 to 300.0, scroll())
        assertEquals(2000.0, width(), "still at 100%")
        // The button is up again.
        mouse(MouseEvent.MOUSE_MOVED, 200.0, 100.0)
        assertEquals(900.0 to 300.0, scroll())
    }

    @Test
    fun `a click switches between fitted and 100 percent at the pointer`() {
        open(large)
        val box = box()
        val x = box.left + 100
        val y = box.top + 50
        val point = 100 / width() * 2000

        page.clickAt(x, y)
        assertFalse(fx { view.zoom.fit })
        assertEquals(2000.0, width())
        assertEquals(x, box().left + point, 1.5, "the point under the pointer stays there")

        // A hand is never quite still.
        drag(x to y, x + 2 to y + 1)
        assertTrue(fx { view.zoom.fit })
        assertEquals(box, box())
    }

    @Test
    fun `a click beside the figure does not zoom`() {
        open(large)
        page.clickAt(number("innerWidth") / 2, 5.0)
        assertTrue(fx { view.zoom.fit })
    }

    @Test
    fun `a drag over a fitted figure neither pans nor zooms, and the next click zooms`() {
        open(large)
        val box = box()

        drag(box.x to box.y, box.x + 5 to box.y, box.x + 5 to box.y + 1)
        assertEquals(box, box())
        assertTrue(fx { view.zoom.fit })
        // Back to where it began: no click either.
        drag(box.x to box.y, box.x + 40 to box.y, box.x to box.y)
        assertTrue(fx { view.zoom.fit })

        page.clickAt(box.x, box.y)
        assertFalse(fx { view.zoom.fit })
    }

    @Test
    fun `the pointer is a hand where the figure can be panned`() {
        open(large)

        fun computed() = page.script("getComputedStyle($FIGURE).cursor")
        assertEquals("zoom-in", computed())
        assertEquals("auto", page.script("getComputedStyle(document.body).cursor"), "beside it")

        fx { view.zoom.actualSize() }
        page.settle()
        mouse(MouseEvent.MOUSE_MOVED, 200.0, 100.0)
        page.until { fx { view.webView.cursor } == Cursor.OPEN_HAND }
        mouse(MouseEvent.MOUSE_PRESSED, 200.0, 100.0)
        mouse(MouseEvent.MOUSE_DRAGGED, 220.0, 100.0)
        page.settle()
        assertEquals("grabbing", computed())
        mouse(MouseEvent.MOUSE_RELEASED, 220.0, 100.0)
        page.settle()
        assertEquals("grab", computed())
    }

    @Test
    fun `a figure that fits at 100 percent has no hand`() {
        open(image("width=\"100\" height=\"60\""))
        fx { view.zoom.actualSize() }
        page.settle()
        assertEquals("zoom-out", page.script("getComputedStyle($FIGURE).cursor"))
    }

    @Test
    fun `a drag moves no copy of the image and selects no text`() {
        open(drawing("width=\"300\" height=\"100\"", "<text y=\"50\" font-size=\"40\">Text to select</text>"))
        val box = box()
        drag(box.left + 5 to box.y, box.x to box.y, box.right - 5 to box.y)
        assertEquals("", page.script("getSelection().toString()"))

        fx { view.show(large) }
        opened.awaitFigure(IMAGE)
        page.script("window.drags = []; addEventListener('dragstart', function (e) { drags.push(e.defaultPrevented) })")
        drag(200.0 to 150.0, 210.0 to 150.0, 260.0 to 150.0, 300.0 to 150.0)
        assertEquals("true", page.script("drags.join()"), "the native drag is prevented")
    }

    @Test
    fun `a drawing zooms as its svg, inside its wrapper`() {
        open(drawing("width=\"100%\" style=\"max-width: 1200px\" viewBox=\"0 0 600 300\""))
        assertEquals(number("innerWidth") - 32, width(), 1.0)
        assertEquals(width() / 2, height(), 1.0)
        awaitColour(Color.RED, box().right - 3, box().bottom - 3)

        fx { view.zoom.actualSize() }
        assertEquals(1200.0 to 600.0, width() to height())
        page.script("window.scrollTo(0, 0)")
        assertEquals(16.0 to 16.0, box().let { it.left to it.top })
        page.script("window.scrollTo(100000, 100000)")
        assertEquals(number("innerWidth") - 16, box().right, 0.5)
        assertEquals(number("innerHeight") - 16, box().bottom, 0.5)
        assertEquals("rgb(1, 2, 3)", page.script("getComputedStyle($FIGURE).color"), "what the wrapper gives")
    }

    @Test
    fun `a drawing without a view box is scaled whole`() {
        open(
            drawing(
                "width=\"200\" height=\"100\"",
                "<rect x=\"190\" y=\"90\" width=\"10\" height=\"10\" fill=\"red\"></rect>",
            ),
        )
        assertEquals(200.0 to 100.0, width() to height())

        fx { view.zoom.zoomIn() }
        assertEquals(250.0 to 125.0, width() to height())
        awaitColour(Color.RED, box().right - 3, box().bottom - 3)
    }

    @ParameterizedTest
    @CsvSource(
        "'viewBox=\"0 0 300 200\"', 300, 200",
        "'viewBox=\"0 0 3000 200\"', 3000, 200",
        "'width=\"100%\" viewBox=\"0 0 30 20\"', 30, 20",
        "'width=\"100\" viewBox=\"0 0 300 200\"', 100, 66",
        "'height=\"70\"', 300, 70",
        "'width=\"120\" height=\"60\"', 120, 60",
    )
    fun `an SVG image has the size at 100 percent that a copy of it has`(
        attributes: String,
        width: Double,
        height: Double,
    ) {
        val content = image(attributes)
        open(content)
        fx { view.zoom.actualSize() }
        assertEquals(width to height, width() to height())
        val copy = WebViewFigureRasterizer().rasterize(content)
        assertEquals(copyScale(width, height, content.kind)!! * width, copy.width.toDouble(), 1.0)

        // Again, now that WebKit has laid it out at another size.
        fx { view.zoom.zoomIn() }
        fx { view.show(image("width=\"10\" height=\"10\"")) }
        page.until { naturalWidth() == 10.0 }
        fx { view.show(content) }
        page.until { naturalWidth() == width }
    }

    @Test
    fun `an SVG image with a width and no height has its size at every opening`() {
        // Its load ends before or after WebKit has laid the page out: without a layout every third opening was wrong.
        val sizes =
            List(12) {
                open(image("width=\"100\" viewBox=\"0 0 300 200\""))
                fx { view.zoom.actualSize() }
                width() to height()
            }
        assertEquals(setOf(100.0 to 66.0), sizes.toSet())
    }

    @Test
    fun `another figure opens fitted, the same one again keeps the zoom and the place`() {
        open(large)
        fx { view.zoom.actualSize() }
        page.script("window.scrollTo(700, 400)")

        fx { view.show(corners(1900, 900, first = "lime"), keepZoom = true) }
        page.until { naturalWidth() == 1900.0 }
        assertEquals(1900.0, width())
        assertEquals(700.0 to 400.0, scroll())
        assertFalse(fx { view.zoom.fit })

        fx { view.show(corners(1800, 900)) }
        page.until { naturalWidth() == 1800.0 }
        page.settle()
        assertTrue(fx { view.zoom.fit })
        assertEquals(number("innerWidth") - 32, width(), 1.0)
        assertCornersPainted()
    }

    @Test
    fun `the shown figure stays until the next has loaded, and an overtaken one never shows`() {
        HeldImageServer(PNG_3X2).use { server ->
            open(large)
            page.script(
                "window.seen = 0; new MutationObserver(function () { seen++ })" +
                    ".observe(document.body, { childList: true })",
            )
            fx { view.show(FigureContent(server.image, FigureKind.BITMAP, false)) }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS))
            page.settle()
            assertEquals(2000.0, naturalWidth(), "the old one still shows")

            val next = image("width=\"100\" height=\"60\"")
            fx { view.show(next) }
            page.until { naturalWidth() == 100.0 }
            server.release()
            // Its load ends after the answer: another image from the server is there only later.
            page.script("window.late = new Image(); late.src = '${server.address}/held.png?2'")
            page.until { page.script("late.complete && late.naturalWidth === 3") == true }
            page.settle()
            assertEquals(100.0, naturalWidth())
            assertEquals(1, (page.script("seen") as Number).toInt(), "one swap")
        }
    }

    @Test
    fun `a figure opens fitted also if it changes before it has loaded, and only then`() {
        HeldImageServer(PNG_3X2).use { server ->
            open(large)
            fx { view.zoom.actualSize() }
            page.script("window.scrollTo(700, 400)")
            fx { view.show(FigureContent(server.image, FigureKind.BITMAP, false)) }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS))

            fx { view.show(corners(1900, 900), keepZoom = true) }
            page.until { naturalWidth() == 1900.0 }
            page.settle()
            assertTrue(fx { view.zoom.fit })
            assertEquals(number("innerWidth") - 32, width(), 1.0)

            fx { view.zoom.actualSize() }
            fx { view.show(corners(1800, 900), keepZoom = true) }
            page.until { naturalWidth() == 1800.0 }
            assertEquals(1800.0, width(), "a change of the shown one keeps the zoom")
        }
    }

    @Test
    fun `an image is shown sized at once, one in the document itself also painted`() {
        fun recordFirst() =
            page.script(
                "window.first = null; new MutationObserver(function () { first = first || " +
                    "[$FIGURE.style.width, $FIGURE.complete].join() }).observe(document.body, { childList: true })",
            )
        HeldImageServer(PNG_3X2).use { server ->
            open(large)
            fx { view.show(FigureContent(server.image, FigureKind.BITMAP, false)) }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS))
            recordFirst()
            server.release()
            page.until { page.script("first") != null }
            assertEquals("3px", page.script("first.split(',')[0]"))
        }
        recordFirst()
        fx { view.show(image("width=\"100\" height=\"60\"")) }
        page.until { page.script("first") != null }
        assertEquals("100px,true", page.script("first"))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `the page has the colours of the figure's document`(dark: Boolean) {
        val expected = if (dark) Color.web("#2b2b2b") else Color.WHITE
        open(image("width=\"100\" height=\"60\"", dark = dark))
        assertEquals(expected, fx { (view.webView.pageFill as Color).run { Color.color(red, green, blue) } })
        awaitColour(expected, 5.0, 5.0)

        // As a document that changes its scheme.
        fx { view.show(image("width=\"100\" height=\"61\"", dark = !dark), keepZoom = true) }
        awaitColour(if (dark) Color.WHITE else Color.web("#2b2b2b"), 5.0, 5.0)
    }

    @ParameterizedTest
    @CsvSource("ESCAPE, close", "LEFT, step -1", "RIGHT, step 1")
    fun `a key of the view works on the page and in the bar, but not with a modifier`(
        code: KeyCode,
        call: String,
    ) {
        open(large)
        for (target in listOf(view.webView, view.closeButton)) {
            calls.clear()
            assertTrue(fire(target, keyPress(code, shortcut = false)), "consumed")
            assertEquals(listOf(call), calls)
        }
        calls.clear()
        for (i in 0..3) {
            val (shift, control, alt, meta) = List(4) { it == i }
            val event = KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, control, alt, meta)
            assertFalse(fire(view.closeButton, event), "$event passes")
        }
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `other keys pass, and the page scrolls with them`() {
        open(large)
        assertFalse(fire(view.counter, keyPress(KeyCode.DOWN, shortcut = false)))
        fx {
            view.zoom.actualSize()
            view.webView.requestFocus()
        }
        page.script("window.scrollTo(0, 0)")
        fire(view.webView, keyPress(KeyCode.DOWN, shortcut = false))
        page.until { scroll().second > 0 }
    }

    @Test
    fun `the zoom keys and the wheel zoom the figure`() {
        open(large)
        assertTrue(fire(view.webView, keyPress(KeyCode.DIGIT0)))
        assertEquals(2000.0, width())
        fx { Event.fireEvent(view.webView, scrollEvent(40.0, shortcut = true)) }
        assertEquals(2200.0, width(), 0.1)
        assertTrue(fire(view.webView, keyPress(KeyCode.DIGIT9)))
        assertTrue(fx { view.zoom.fit })
        assertEquals(number("innerWidth") - 32, width(), 1.0)
    }

    @Test
    fun `the buttons do what their tooltips say and take no focus`(robot: FxRobot) {
        open(large)
        robot.interact { view.place(2, 3) }
        val buttons = listOf(view.previousButton, view.nextButton, view.closeButton)
        assertEquals(
            listOf("Previous (Left)", "Next (Right)", "Close (Escape)"),
            buttons.map { fx { it.tooltip.text } },
        )
        for (button in buttons) robot.interact { button.fire() }
        assertEquals(listOf("step -1", "step 1", "close"), calls)
        val all = fx { view.node.lookupAll(".button").filterIsInstance<Button>() }
        assertTrue(all.size >= 7, "$all")
        for (button in all) assertFalse(fx { button.isFocusTraversable }, "$button")
    }

    @Test
    fun `the counter says the place, the ends are disabled and nothing moves while stepping`(robot: FxRobot) {
        open(large)
        val places = mutableSetOf<Double>()
        for (number in 1..12) {
            robot.interact { view.place(number, 12) }
            assertEquals("$number / 12", fx { view.counter.text })
            assertEquals(number == 1, fx { view.previousButton.isDisabled }, "previous at $number")
            assertEquals(number == 12, fx { view.nextButton.isDisabled }, "next at $number")
            places += fx { view.counter.width }
            places += fx { view.counter.localToScene(0.0, 0.0).x }
            val text = fx { view.counter.lookup(".text").boundsInParent }
            assertEquals(fx { view.counter.width } / 2, text.centerX, 1.0, "centred")
        }
        assertEquals(2, places.size, "$places")
        assertTrue(fx { view.counter.width } > 0)
    }

    @Test
    fun `a single figure has no previous and next`(robot: FxRobot) {
        open(large)
        assertFalse(shown(view.previousButton), "as opened")
        robot.interact { view.place(1, 2) }
        assertTrue(shown(view.previousButton) && shown(view.counter) && shown(view.nextButton))
        robot.interact { view.place(1, 1) }
        assertFalse(shown(view.previousButton) || shown(view.counter) || shown(view.nextButton))
        // Neither painted nor taking room: each alone would hide the other's lack from shown.
        val group = fx { generateSequence<Node>(view.previousButton) { it.parent }.first { it is ToolbarGroup } }
        assertEquals(false to false, fx { group.isVisible to group.isManaged })
        assertTrue(shown(view.closeButton))
    }

    /** Whether [node] and all around it are visible and take room. */
    private fun shown(node: Node) =
        fx { generateSequence(node) { it.parent }.all { it.isVisible && it.isManaged } && node.scene != null }

    @Test
    fun `the message shows while the figure is kept and goes with the next one`(robot: FxRobot) {
        open(drawing("width=\"300\" height=\"200\""))
        assertEquals(false to false, fx { view.message.isVisible to view.message.isManaged })
        robot.interact { view.kept = true }
        assertEquals("Does not parse, showing the last drawing", fx { view.message.text })
        assertTrue(shown(view.message))
        assertEquals(0.75, fx { view.message.opacity }, "muted")
        assertEquals(fx { view.message.text }, fx { view.message.tooltip?.text }, "whole where the bar cuts it")

        robot.interact { view.kept = false }
        assertFalse(shown(view.message))
    }

    @Test
    fun `the bar wraps in a pane of 300 pixels and shows everything`(robot: FxRobot) {
        open(large)
        robot.interact {
            (view.node.parent as Region).maxWidth = 300.0
            view.place(2, 7)
            view.kept = true
        }
        page.settle()
        val bar = fx { (view.node as BorderPane).top as Region }
        assertEquals(Insets(2.0, 6.0, 2.0, 6.0), fx { bar.padding }, "as the preview's own toolbar")
        val area = fx { view.node.localToScene(view.node.layoutBounds) }
        assertEquals(300.0, area.width)
        val nodes =
            fx { view.node.lookupAll(".button").filter { it.isVisible } } + view.message + view.counter +
                view.zoom.level
        val boxes: List<Bounds> = nodes.map { fx { it.localToScene(it.layoutBounds) } }
        for ((node, box) in nodes.zip(boxes)) {
            assertTrue(box.minX >= area.minX && box.maxX <= area.maxX && box.width > 0, "$node $box in $area")
        }
        for ((i, one) in boxes.withIndex()) {
            for (other in boxes.drop(i + 1)) {
                val apart =
                    one.maxX <= other.minX + 0.5 || other.maxX <= one.minX + 0.5 ||
                        one.maxY <= other.minY + 0.5 || other.maxY <= one.minY + 0.5
                assertTrue(apart, "$one over $other")
            }
        }
        assertTrue(number("innerHeight") > 200)
        assertEquals(number("innerWidth") - 32, width(), 1.0)
    }

    @Test
    fun `the view asks its pane for no width`() {
        open(large)
        assertEquals(0.0, fx { view.node.minWidth(-1.0) })
    }

    @Test
    fun `it has the focus when asked to take it, and only then`(robot: FxRobot) {
        val other = Button("other")
        open(large)
        robot.interact {
            container.children.setAll(VBox(other, view.node.parent))
            other.requestFocus()
        }
        assertFalse(fx { view.hasFocus() })
        robot.interact { view.focus() }
        assertTrue(fx { view.webView.isFocused })
        assertTrue(fx { view.hasFocus() })
        // The bar counts too.
        robot.interact { view.closeButton.requestFocus() }
        assertTrue(fx { view.hasFocus() })
    }

    @Test
    fun `asked for the focus before it is in the scene, it takes it once it is`(robot: FxRobot) {
        lateinit var page: WebView
        robot.interact {
            val view = FigureView(false, true, {}, {}) {}
            view.focus()
            container.children.setAll(view.node)
            page = view.webView
        }
        assertTrue(fx { page.isFocused })

        // Closed before that, it does not.
        robot.interact {
            val view = FigureView(false, true, {}, {}) {}
            view.focus()
            view.close()
            val other = Button("other")
            container.children.setAll(other, view.node)
            other.requestFocus()
            page = view.webView
        }
        assertFalse(fx { page.isFocused })
    }

    @Test
    fun `closing empties the page and shows nothing again`(robot: FxRobot) {
        open(large)
        // Which it now knows as the one shown.
        robot.interact { view.show(large) }
        robot.interact { assertNotNull(view.copy).copy() }
        page.until { fx { view.copy?.message?.text } == "Copied" }
        robot.interact { view.close() }
        assertEquals("", fx { view.copy?.message?.text })
        runCatching { page.until { page.script("document.images.length") == 0 } }
        assertEquals(0, page.script("document.images.length"))
        assertNull(fx { view.content })
        robot.interact { assertNotNull(view.copy).copy() }
        assertEquals("Not copied: nothing to copy", fx { view.copy?.message?.text })
        assertEquals("undefined", page.script("typeof window.sluide"))
        robot.interact { view.show(large) }
        assertNull(fx { view.content }, "gone for good")
        page.settle()
        assertEquals(0, page.script("document.images.length"))
        assertEquals(emptyList(), calls)
    }

    private companion object {
        const val WIDTH = 600.0
        const val HEIGHT = 420.0

        const val IMAGE = "document.querySelector('body > img')"
    }
}
