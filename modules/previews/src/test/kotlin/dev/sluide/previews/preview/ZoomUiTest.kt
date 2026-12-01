package dev.sluide.previews.preview

import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.syntaxHighlighters
import dev.sluide.editors.core.zoom.ZoomSteps
import dev.sluide.editors.image.ImageFileViewer
import dev.sluide.editors.image.SvgFileViewer
import dev.sluide.editors.image.imageWebView
import dev.sluide.editors.image.imageZoom
import dev.sluide.editors.mermaid.MermaidFileViewer
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.keyPress
import dev.sluide.editors.preview.pinchEvent
import dev.sluide.editors.preview.press
import dev.sluide.editors.preview.scrollEvent
import dev.sluide.editors.preview.sourceArea
import javafx.concurrent.Worker
import javafx.event.Event
import javafx.event.EventHandler
import javafx.event.EventType
import javafx.geometry.Point2D
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.control.TextField
import javafx.scene.control.ToggleButton
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.scene.text.Text
import javafx.scene.web.WebView
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.awt.image.BufferedImage
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.io.path.writeText
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The registry with Mermaid's highlighter, which the Mermaid viewer needs (the shared registry has none). */
private val mermaidHighlighters by lazy {
    syntaxHighlighters("dev.sluide.fileviewers.highlight", "dev.sluide.editors.mermaid")
}

/**
 * Zoom (ADR 0033, ADR 0083) beyond the basics of the image and preview tests: keys, wheel and pinch fired at the
 * web view, clamping, fit and resizing, clicks, scrolling, and the notebook preview that zooms as a document. Needs a
 * display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ZoomUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(container, 600.0, 400.0)
        stage.show()
    }

    /**
     * The stage is shared with the other test classes: once a test sized it, it would keep that size for their scenes.
     * Sizing it to the scene again lets it follow them.
     */
    @AfterEach
    fun sizeStageToScene() {
        fx { stage.sizeToScene() }
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun WebView.script(code: String): Any? = fx { engine.executeScript(code) }

    private fun WebView.number(code: String) = (script(code) as Number).toDouble()

    private fun WebView.imageWidth() = number("document.querySelector('img').getBoundingClientRect().width")

    private fun awaitLoaded(webView: WebView) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { webView.engine.loadWorker.state == Worker.State.SUCCEEDED } &&
                webView.script("document.querySelector('img') && document.querySelector('img').complete") == true
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun png(
        name: String,
        width: Int,
        height: Int,
    ): Path =
        dir.resolve(name).also {
            ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", it.toFile())
        }

    private fun showImage(
        robot: FxRobot,
        width: Int,
        height: Int,
    ): FileView {
        val view = fx { ImageFileViewer().open(png("image.png", width, height)) }
        robot.interact { container.children.setAll(view.node) }
        awaitLoaded(view.imageWebView)
        return view
    }

    /**
     * Fires [event] at [target] and returns whether a filter consumed it: an event that nothing consumed also reaches
     * a handler on the container, further up.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Event> fire(
        target: Node,
        event: T,
    ): Boolean {
        var reached = false
        val handler = EventHandler<T> { reached = true }
        val type = event.eventType as EventType<T>
        fx {
            container.addEventHandler(type, handler)
            try {
                Event.fireEvent(target, event)
            } finally {
                container.removeEventHandler(type, handler)
            }
        }
        return !reached
    }

    private fun key(
        view: FileView,
        code: KeyCode,
        shortcut: Boolean = true,
    ) = fire(view.imageWebView, keyPress(code, shortcut = shortcut))

    private fun FileView.state() = fx { imageZoom.scale to imageZoom.fit }

    private fun FileView.scale() = fx { imageZoom.scale }

    @Test
    fun `Shortcut with plus, equals and numpad plus zooms in, with minus and numpad minus out, and consumes the key`(
        robot: FxRobot,
    ) {
        val view = showImage(robot, 400, 200)
        for (code in listOf(KeyCode.EQUALS, KeyCode.PLUS, KeyCode.ADD)) {
            assertTrue(key(view, KeyCode.DIGIT0), "100% consumed")
            assertTrue(key(view, code), "$code consumed")
            assertEquals(1.25, view.scale(), "$code")
            assertEquals(500.0, view.imageWebView.imageWidth(), "$code")
            assertFalse(fx { view.imageZoom.fit }, "$code")
        }
        for (code in listOf(KeyCode.MINUS, KeyCode.SUBTRACT)) {
            assertTrue(key(view, KeyCode.DIGIT0))
            assertTrue(key(view, code), "$code consumed")
            assertEquals(0.75, view.scale(), "$code")
            assertEquals(300.0, view.imageWebView.imageWidth(), "$code")
        }
    }

    @Test
    fun `the zoom controls of an SVG sit on the left of the toolbar, after Soft Wrap`(robot: FxRobot) {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="120" height="60"></svg>"""
        val view = fx { SvgFileViewer().open(dir.resolve("logo.svg").apply { writeText(svg) }) as PreviewFileView }
        robot.interact { container.children.setAll(view.node) }
        awaitLoaded(view.webView)

        val leading = fx { (view.node.lookup(".preview-toolbar") as WrappingToolbar).leading.toList() }

        assertSame(view.source.softWrapButton, leading[0])
        assertSame(view.zoom.node, leading[1])
    }

    @Test
    fun `Shortcut with 0 and numpad 0 shows 100 percent, with 9 and numpad 9 fits`(robot: FxRobot) {
        val view = showImage(robot, 2000, 100)
        val fitted = view.scale()
        assertTrue(fitted < 0.5, "fitted: $fitted")
        for (code in listOf(KeyCode.DIGIT0, KeyCode.NUMPAD0)) {
            assertTrue(key(view, KeyCode.DIGIT9))
            assertTrue(key(view, KeyCode.EQUALS))
            assertTrue(key(view, code), "$code consumed")
            assertEquals(1.0, view.scale(), "$code")
            assertEquals(2000.0, view.imageWebView.imageWidth(), "$code")
            assertFalse(fx { view.imageZoom.fit })
        }
        for (code in listOf(KeyCode.DIGIT9, KeyCode.NUMPAD9)) {
            assertTrue(key(view, KeyCode.DIGIT0))
            assertTrue(key(view, code), "$code consumed")
            assertEquals(fitted, view.scale(), 1e-9, "$code")
            assertTrue(view.imageWebView.imageWidth() < 600, "$code")
            assertTrue(fx { view.imageZoom.fit && view.imageZoom.fitButton?.isSelected == true }, "$code")
        }
    }

    @Test
    fun `zoom keys in the source editor of a Mermaid file do not zoom the preview`(robot: FxRobot) {
        val file = dir.resolve("flow.mmd").apply { writeText("flowchart TD\n  A --> B\n") }
        val view = fx { MermaidFileViewer(mermaidHighlighters).open(file) as PreviewFileView }
        robot.interact { container.children.setAll(view.node) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state } ==
                Worker.State.SUCCEEDED
        }
        view.webView.script("window.drawn = false; sluide.renderDiagrams().then(function () { window.drawn = true; })")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.webView.script("window.drawn === true") == true }
        assertEquals(PreviewMode.SPLIT, view.mode.get())
        val zoom = view.zoom
        val before = fx { zoom.scale to zoom.fit }
        assertTrue(before.second)

        val codes =
            listOf(
                KeyCode.EQUALS,
                KeyCode.PLUS,
                KeyCode.ADD,
                KeyCode.MINUS,
                KeyCode.SUBTRACT,
                KeyCode.DIGIT0,
                KeyCode.NUMPAD0,
                KeyCode.DIGIT9,
                KeyCode.NUMPAD9,
            )
        for (code in codes) {
            fire(view.sourceArea, keyPress(code))
            assertEquals(before, fx { zoom.scale to zoom.fit }, "$code in the source")
        }
        assertEquals("100%", fx { zoom.level.text })

        // The same key on the preview does zoom.
        assertTrue(fire(view.webView, keyPress(KeyCode.EQUALS)))
        assertEquals(1.25, fx { zoom.scale })
        assertFalse(fx { zoom.fit })
    }

    @Test
    fun `Shortcut with the wheel zooms in and out around the pointer and consumes the event`(robot: FxRobot) {
        val view = showImage(robot, 400, 200)
        assertTrue(fire(view.imageWebView, scrollEvent(40.0, shortcut = true)), "consumed")
        assertEquals(1.1, view.scale(), 1e-6)
        assertEquals(440.0, view.imageWebView.imageWidth(), 0.5)
        assertFalse(fx { view.imageZoom.fit })

        assertTrue(fire(view.imageWebView, scrollEvent(-40.0, shortcut = true)), "consumed")
        assertTrue(fire(view.imageWebView, scrollEvent(-40.0, shortcut = true)), "consumed")
        assertEquals(1 / 1.1, view.scale(), 1e-6)
        assertTrue(view.scale() < 1.0)
        assertEquals("91%", fx { view.imageZoom.level.text })
    }

    @Test
    fun `pinching zooms by the zoom factor of the event`(robot: FxRobot) {
        val view = showImage(robot, 400, 200)
        assertTrue(fire(view.imageWebView, pinchEvent(1.5)), "consumed")
        assertEquals(1.5, view.scale(), 1e-6)
        assertEquals(600.0, view.imageWebView.imageWidth(), 0.5)
        assertFalse(fx { view.imageZoom.fit })

        assertTrue(fire(view.imageWebView, pinchEvent(0.5)))
        assertEquals(0.75, view.scale(), 1e-6)
        assertEquals(300.0, view.imageWebView.imageWidth(), 0.5)
    }

    /** The image pixel under [point] (web view coordinates, the page's viewport). */
    private fun FileView.pixelUnder(point: Point2D): Point2D {
        val box = "document.querySelector('img').getBoundingClientRect()"
        val left = imageWebView.number("$box.left")
        val top = imageWebView.number("$box.top")
        val scale = imageWebView.number("$box.width") / 2000
        return Point2D((point.x - left) / scale, (point.y - top) / scale)
    }

    @Test
    fun `the wheel and pinching keep the point under the pointer in place`(robot: FxRobot) {
        val view = showImage(robot, 2000, 1500)
        robot.interact { view.imageZoom.actualSizeButton.fire() }
        view.imageWebView.script("window.scrollTo(300, 200)")
        // The events are at (100, 100) in the scene, which is below the toolbar in the web view.
        val pointer = fx { view.imageWebView.sceneToLocal(100.0, 100.0) }
        val start = view.pixelUnder(pointer)
        assertTrue(start.x > 300 && start.y > 200, "scrolled: $start")

        // Each zoom against the pixel under the pointer before it: the page scrolls by whole pixels, so the fractions it
        // drops would add up over several zooms.
        for (event in listOf(
            scrollEvent(40.0, shortcut = true),
            pinchEvent(1.5),
            scrollEvent(-80.0, shortcut = true),
            pinchEvent(0.8),
        )) {
            val scale = view.scale()
            val pixel = view.pixelUnder(pointer)
            assertTrue(fire(view.imageWebView, event))
            assertTrue(abs(view.scale() - scale) > 0.01, "zoomed from $scale")
            val now = view.pixelUnder(pointer)
            val at =
                "at ${view.scale()} from $scale, scrolled to ${view.imageWebView.number("window.scrollX")}, " +
                    "${view.imageWebView.number("window.scrollY")}, pointer $pointer"
            assertEquals(pixel.x, now.x, 2.0, "x $at")
            assertEquals(pixel.y, now.y, 2.0, "y $at")
        }
    }

    @Test
    fun `the mode toggles leave the focus in the preview, which the view focuses when it is shown alone`(
        robot: FxRobot,
    ) {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="120" height="60"></svg>"""
        val view = fx { SvgFileViewer().open(dir.resolve("logo.svg").apply { writeText(svg) }) as PreviewFileView }
        robot.interact { container.children.setAll(view.node) }
        awaitLoaded(view.webView)
        val zoom = view.zoom

        robot.interact { view.focusText() }
        assertEquals(view.webView, fx { container.scene.focusOwner }, "Preview: the preview")
        robot.interact { view.mode.set(PreviewMode.SPLIT) }
        robot.interact { view.focusText() }
        assertEquals(view.sourceArea, fx { container.scene.focusOwner }, "Split: the source")

        robot.interact { view.webView.requestFocus() }
        val preview = fx { view.node.lookupAll(".preview-mode").first { (it as ToggleButton).text == "Preview" } }
        click(preview)
        assertEquals(PreviewMode.PREVIEW, view.mode.get())
        assertEquals(view.webView, fx { container.scene.focusOwner }, "the toggle takes no focus")
        robot.press(fx { container.scene.focusOwner }, KeyCode.EQUALS, shortcut = true)
        assertEquals(1.25, fx { zoom.scale })
    }

    /** A primary click on [node] as the mouse makes it: press, release, click. */
    private fun click(node: Node) {
        for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            val event =
                MouseEvent(
                    type,
                    1.0,
                    1.0,
                    1.0,
                    1.0,
                    MouseButton.PRIMARY,
                    1,
                    false,
                    false,
                    false,
                    false,
                    type == MouseEvent.MOUSE_PRESSED,
                    false,
                    false,
                    false,
                    false,
                    true,
                    null,
                )
            fx { Event.fireEvent(node, event) }
        }
    }

    @Test
    fun `zooming in stops at 1600 percent and zooming out at 10 percent`(robot: FxRobot) {
        val view = showImage(robot, 400, 200)
        repeat(25) { robot.interact { view.imageZoom.zoomInButton.fire() } }
        assertEquals("1600%", fx { view.imageZoom.level.text })
        assertEquals(16.0, view.scale())
        assertEquals(6400.0, view.imageWebView.imageWidth(), 0.5)

        repeat(30) { robot.interact { view.imageZoom.zoomOutButton.fire() } }
        assertEquals("10%", fx { view.imageZoom.level.text })
        assertEquals(0.1, view.scale())
        assertEquals(40.0, view.imageWebView.imageWidth(), 0.5)

        // The wheel and pinching stop there as well.
        repeat(5) { fire(view.imageWebView, pinchEvent(0.5)) }
        assertEquals("10%", fx { view.imageZoom.level.text })
        assertEquals(40.0, view.imageWebView.imageWidth(), 0.5)
        repeat(10) { fire(view.imageWebView, pinchEvent(4.0)) }
        assertEquals("1600%", fx { view.imageZoom.level.text })
        assertEquals(6400.0, view.imageWebView.imageWidth(), 0.5)
    }

    @Test
    fun `Fit never enlarges a small image`(robot: FxRobot) {
        val view = showImage(robot, 100, 50)
        assertEquals(100.0, view.imageWebView.imageWidth())
        robot.interact { view.imageZoom.zoomInButton.fire() }
        assertEquals(125.0, view.imageWebView.imageWidth())
        robot.interact { checkNotNull(view.imageZoom.fitButton).fire() }
        assertEquals(100.0, view.imageWebView.imageWidth())
        assertEquals(1.0, view.scale())
        assertEquals("100%", fx { view.imageZoom.level.text })
        assertTrue(fx { view.imageZoom.fit && view.imageZoom.fitButton?.isSelected == true })

        robot.interact { stage.width = 1000.0 }
        // An enlarging relayout would come after the resize through the page; nothing marks that none follows.
        WaitForAsyncUtils.sleep(200, TimeUnit.MILLISECONDS)
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(100.0, view.imageWebView.imageWidth(), "a bigger view does not enlarge it")
        assertEquals(1.0, view.scale())
    }

    @Test
    fun `a fitted large image follows the size of the view, a zoomed one does not`(robot: FxRobot) {
        val view = showImage(robot, 3000, 2000)
        val small = view.scale()
        assertTrue(small < 0.2, "fitted: $small")
        assertTrue(fx { view.imageZoom.fit })

        robot.interact { stage.width = 1000.0 }
        robot.interact { stage.height = 800.0 }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.scale() > small * 1.2 }
        val bigger = view.scale()
        assertTrue(bigger < 1.0, "still below 100%: $bigger")
        assertTrue(fx { view.imageZoom.fit && view.imageZoom.fitButton?.isSelected == true })
        assertEquals(ZoomSteps.label(bigger), fx { view.imageZoom.level.text })
        assertEquals(3000 * bigger, view.imageWebView.imageWidth(), 1.0)

        robot.interact { stage.width = 500.0 }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.scale() < bigger * 0.9 }
        assertTrue(fx { view.imageZoom.fit })

        // A manual zoom stays where it is, however the view is resized.
        robot.interact { view.imageZoom.zoomInButton.fire() }
        val manual = view.scale()
        assertFalse(fx { view.imageZoom.fit })
        val width = view.imageWebView.imageWidth()
        robot.interact { stage.width = 900.0 }
        robot.interact { stage.height = 500.0 }
        // A rescale of the zoomed image would come after the resize through the page; nothing marks its absence.
        WaitForAsyncUtils.sleep(200, TimeUnit.MILLISECONDS)
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(manual, view.scale())
        assertEquals(width, view.imageWebView.imageWidth(), 0.5)
        assertFalse(fx { view.imageZoom.fit })
    }

    @Test
    fun `clicking Fit while fitted keeps it selected and fitted`(robot: FxRobot) {
        val view = showImage(robot, 2000, 100)
        val fitted = view.imageWebView.imageWidth()
        assertTrue(fitted < 600)
        robot.interact { checkNotNull(view.imageZoom.fitButton).fire() }
        assertTrue(fx { view.imageZoom.fitButton?.isSelected == true }, "still selected")
        assertTrue(fx { view.imageZoom.fit })
        assertEquals(fitted, view.imageWebView.imageWidth(), 0.5)
        assertEquals(true, view.imageWebView.script("document.body.classList.contains('fitted')"))
    }

    @Test
    fun `a click from a fixed scale other than 100 percent goes back to fit`(robot: FxRobot) {
        val view = showImage(robot, 2000, 100)
        val fitted = view.imageWebView.imageWidth()
        robot.interact { view.imageZoom.actualSizeButton.fire() }
        robot.interact { view.imageZoom.zoomInButton.fire() }
        assertEquals("125%", fx { view.imageZoom.level.text })
        assertEquals(2500.0, view.imageWebView.imageWidth(), 0.5)

        view.imageWebView.script("document.body.click()")
        assertTrue(fx { view.imageZoom.fit && view.imageZoom.fitButton?.isSelected == true })
        assertEquals(fitted, view.imageWebView.imageWidth(), 0.5)

        robot.interact { view.imageZoom.zoomOutButton.fire() }
        assertFalse(fx { view.imageZoom.fit })
        view.imageWebView.script("document.body.click()")
        assertTrue(fx { view.imageZoom.fit })
        assertEquals(fitted, view.imageWebView.imageWidth(), 0.5)
    }

    @Test
    fun `a zoomed image scrolls to every edge`(robot: FxRobot) {
        val view = showImage(robot, 400, 200)
        robot.interact { view.imageZoom.actualSizeButton.fire() }
        repeat(5) { robot.interact { view.imageZoom.zoomInButton.fire() } }
        assertEquals("400%", fx { view.imageZoom.level.text })
        assertEquals(1600.0, view.imageWebView.imageWidth(), 0.5)
        val web = view.imageWebView
        val maxX = web.number("document.documentElement.scrollWidth - window.innerWidth")
        val maxY = web.number("document.documentElement.scrollHeight - window.innerHeight")
        assertTrue(maxX > 0 && maxY > 0, "the page is larger than the view: $maxX x $maxY")

        web.script("window.scrollTo(0, 0)")
        assertEquals(0.0, web.number("window.scrollX"))
        assertEquals(0.0, web.number("window.scrollY"))
        assertTrue(web.number("document.querySelector('img').getBoundingClientRect().left") >= 0.0, "left")
        assertTrue(web.number("document.querySelector('img').getBoundingClientRect().top") >= 0.0, "top")

        web.script("window.scrollTo(document.documentElement.scrollWidth, document.documentElement.scrollHeight)")
        assertEquals(maxX, web.number("window.scrollX"), 1.0)
        assertEquals(maxY, web.number("window.scrollY"), 1.0)
        assertTrue(
            web.number("document.querySelector('img').getBoundingClientRect().left + window.scrollX") >= 0.0,
            "left, in the page",
        )
        assertTrue(
            web.number("document.querySelector('img').getBoundingClientRect().top + window.scrollY") >= 0.0,
            "top, in the page",
        )
        assertTrue(
            web.number("document.querySelector('img').getBoundingClientRect().right") <=
                web.number("window.innerWidth") + 1,
            "the right edge shows at the end",
        )
        assertTrue(
            web.number("document.querySelector('img').getBoundingClientRect().bottom") <=
                web.number("window.innerHeight") + 1,
            "the bottom edge shows at the end",
        )
    }

    @Test
    fun `an image view asked for the focus before it is shown takes it once it is, and the zoom keys work at once`(
        robot: FxRobot,
    ) {
        val view = fx { ImageFileViewer().open(png("image.png", 400, 200)) }
        robot.interact {
            view.focus()
            container.children.setAll(view.node)
        }
        awaitLoaded(view.imageWebView)
        WaitForAsyncUtils.waitForFxEvents()

        assertSame(view.imageWebView, fx { container.scene.focusOwner })
        assertEquals(1.0, view.scale())
        robot.interact { Event.fireEvent(container.scene.focusOwner, keyPress(KeyCode.EQUALS)) }
        assertEquals(1.25, view.scale())
    }

    @Test
    fun `an image view shown again takes the focus only when asked for it`(robot: FxRobot) {
        val view = showImage(robot, 400, 200)
        val other = TextField()
        robot.interact { container.children.setAll(other) }
        robot.interact { other.requestFocus() }
        assertSame(other, fx { container.scene.focusOwner })

        robot.interact { container.children.setAll(other, view.node) }
        assertSame(other, fx { container.scene.focusOwner }, "not on its own")

        robot.interact { view.focus() }
        assertSame(view.imageWebView, fx { container.scene.focusOwner })
    }

    @Test
    fun `an image view that is disposed before it gets its scene does not take the focus`(robot: FxRobot) {
        val file = png("late.png", 40, 40)
        val view = fx { ImageFileViewer().open(file) }
        val other = TextField()
        robot.interact { container.children.setAll(other) }
        robot.interact { other.requestFocus() }
        robot.interact {
            view.focus()
            container.children.add(view.node)
            view.dispose()
        }
        WaitForAsyncUtils.waitForFxEvents()
        assertSame(other, fx { container.scene.focusOwner })
    }

    @Test
    fun `the zoom level keeps its width, and the buttons beside it their place, at every zoom`(robot: FxRobot) {
        // Inherited like the editor font in the app: the width has to follow the label's font.
        fx { container.style = "-fx-font-size: 24px" }
        val view = showImage(robot, 400, 200)
        val zoom = view.imageZoom
        robot.interact { container.applyCss() }

        fun measure() =
            fx {
                zoom.node.applyCss()
                (zoom.node as Parent).layout()
                zoom.level.width to zoom.zoomInButton.layoutX
            }

        val fit = measure()
        assertTrue(fit.first > 0)
        val states =
            listOf<Pair<String, () -> Unit>>(
                "100%" to zoom::actualSize,
                "1600%" to { repeat(20) { zoom.zoomIn() } },
                "10%" to { repeat(20) { zoom.zoomOut() } },
                "100%" to zoom::actualSize,
            )
        for ((text, action) in states) {
            robot.interact { action() }
            assertEquals(text, fx { zoom.level.text })
            assertEquals(fit, measure(), text)
            // No ellipsis, and nothing clipped: the text shown is the whole text, and it fits inside the label.
            val shown = fx { zoom.level.lookup(".text") as Text }
            assertEquals(text, shown.text, text)
            val room = fx { zoom.level.width - zoom.level.insets.left - zoom.level.insets.right }
            assertTrue(
                fx { shown.layoutBounds.width } <= room + 0.5,
                "$text: ${fx { shown.layoutBounds.width }} > $room",
            )
        }
        fx { container.style = "" }
    }
}
