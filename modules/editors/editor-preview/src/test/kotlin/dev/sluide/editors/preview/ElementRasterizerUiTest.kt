package dev.sluide.editors.preview

import dev.sluide.testsupport.LogCapture
import javafx.scene.Group
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.text.FontSmoothingType
import javafx.scene.web.WebView
import javafx.stage.Popup
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.awt.image.BufferedImage
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The offscreen view that SVG export and Copy Image draw in. Needs a display (`uiTest`). */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class ElementRasterizerUiTest {
    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(StackPane(), 200.0, 100.0)
        stage.show()
    }

    private val timeout = Duration.ofSeconds(30)

    private fun <T> fx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T> { read() }.get(10, TimeUnit.SECONDS)

    private fun hosts() = fx { (stage.scene.root as StackPane).childrenUnmodifiable.filterIsInstance<Group>() }

    private fun red(
        width: Int,
        height: Int,
    ) = "<style>html, body { margin: 0; overflow: hidden; } " +
        "#svg { position: absolute; left: 0; top: 0; background: red; }</style>" +
        "<div id='svg' style='width: ${width}px; height: ${height}px'></div>"

    /** Starts a drawing that stays loading and calls [check] with its view while it does. */
    private fun whileLoading(
        rasterize: (String) -> Unit,
        check: (Group, WebView) -> Unit,
    ) {
        HeldImageServer().use { server ->
            val drawing = CompletableFuture.runAsync { runCatching { rasterize(server.image) } }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS), "not asked for")
            val host = hosts().single()
            fx { check(host, host.children.single() as WebView) }
            server.release()
            drawing.get(20, TimeUnit.SECONDS)
        }
    }

    @Test
    fun `the view is unseen, out of the way and without the focus`() {
        whileLoading({ ElementRasterizer(timeout).read(it) { } }) { host, view ->
            assertFalse(host.isManaged, "laid out")
            assertEquals(0.0, host.opacity)
            assertTrue(host.isMouseTransparent, "takes the mouse")
            assertTrue(host.layoutX < -10000 && host.layoutY < -10000, "${host.layoutX}, ${host.layoutY}")
            assertFalse(view.isFocusTraversable, "takes the focus")
            assertEquals(FontSmoothingType.GRAY, view.fontSmoothingType)
            // Sized by the window's layout, as an SVG export has it.
            assertTrue(view.prefWidth != 0.0, "no size")
        }
    }

    @Test
    fun `with unsizedLoad the page loads in a view of no size`() {
        whileLoading({ ElementRasterizer(timeout, unsizedLoad = true).read(it) { } }) { _, view ->
            assertEquals(0.0 to 0.0, view.prefWidth to view.prefHeight)
            assertEquals(0.0 to 0.0, view.maxWidth to view.maxHeight)
        }
    }

    @Test
    fun `sizes one short of whole tiles are drawn in full`() {
        val image = ElementRasterizer(timeout, tile = 64).draw(red(127, 127)) { 127 to 127 }

        assertEquals("ffff0000", "%08x".format(image.getRGB(126, 126)))
    }

    @Test
    fun `an error in reading the page ends the call with its message and is logged`() {
        LogCapture(ElementRasterizer::class.java.name).use { log ->
            // Short, so that a failure that is not passed on fails the test before pitest gives up on it.
            val rasterizer = ElementRasterizer(Duration.ofSeconds(3))

            val failure = assertFailsWith<IOException> { rasterizer.read(red(1, 1)) { error("boom") } }
            val unnamed = assertFailsWith<IOException> { rasterizer.read(red(1, 1)) { throw NullPointerException() } }

            assertEquals("boom", failure.message)
            assertEquals("NullPointerException", unnamed.message)
            assertEquals(listOf(Level.SEVERE, Level.SEVERE), log.lines.map { it.first })
        }
    }

    @Test
    fun `a cancelled load ends the call at once`() {
        HeldImageServer().use { server ->
            val call = CompletableFuture.supplyAsync { ElementRasterizer(timeout).read(server.image) { } }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS), "not asked for")

            val view = hosts().single().children.single() as WebView
            fx { view.engine.loadWorker.cancel() }

            val failure = assertFailsWith<ExecutionException> { call.get(3, TimeUnit.SECONDS) }
            assertEquals("Not loaded", failure.cause?.message)
        }
    }

    @Test
    fun `an interrupted call ends as such and stays interrupted`() {
        HeldImageServer().use { server ->
            var outcome: Pair<Throwable?, Boolean>? = null
            val call =
                thread {
                    val failure = runCatching { ElementRasterizer(timeout).read(server.image) { } }.exceptionOrNull()
                    outcome = failure to Thread.currentThread().isInterrupted
                }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS), "not asked for")

            call.interrupt()
            call.join(10_000)

            assertTrue(outcome?.first is InterruptedIOException, "$outcome")
            assertEquals(true, outcome?.second, "the interrupt is lost")
        }
    }

    @Test
    fun `a call on the FX thread says why it is refused`() {
        val call = WaitForAsyncUtils.asyncFx<BufferedImage> { ElementRasterizer(timeout).draw(red(1, 1)) { 1 to 1 } }

        val failure = assertFailsWith<ExecutionException> { call.get(10, TimeUnit.SECONDS) }

        assertEquals("Rasterising blocks; not on the FX thread", failure.cause?.message)
    }

    @Test
    fun `a tile has at least one pixel`() {
        val failure = assertFailsWith<IllegalArgumentException> { ElementRasterizer(timeout, tile = 0) }

        assertEquals("Tile 0", failure.message)
        ElementRasterizer(timeout, tile = 1)
    }

    @Test
    fun `popups and windows without a pane are not drawn in`(robot: FxRobot) {
        val other = fx { Stage() }
        val popup = fx { Popup() }
        try {
            // With the focus, as a window of another kind or of another app has it: a usable one is drawn in all the same.
            robot.interact {
                other.scene = Scene(Group(), 100.0, 100.0)
                other.show()
                other.requestFocus()
            }
            WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { other.isFocused && !stage.isFocused } }
            ElementRasterizer(timeout).read(red(1, 1)) { }

            robot.interact {
                popup.content.add(StackPane())
                popup.show(other)
                stage.hide()
            }

            val failure = assertFailsWith<IOException> { ElementRasterizer(timeout).read(red(1, 1)) { } }

            assertEquals("No window to draw in", failure.message)
        } finally {
            robot.interact {
                popup.hide()
                other.hide()
                stage.show()
            }
        }
    }
}
