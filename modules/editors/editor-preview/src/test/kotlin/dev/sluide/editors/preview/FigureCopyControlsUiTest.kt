package dev.sluide.editors.preview

import dev.sluide.testsupport.LogCapture
import javafx.animation.Animation
import javafx.css.PseudoClass
import javafx.event.ActionEvent
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.image.Image
import javafx.scene.image.WritableImage
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignC
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.awt.image.BufferedImage
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Copy Image button and its message. Needs a display, see `uiTest`. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FigureCopyControlsUiTest {
    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 400.0, 100.0)
        stage.show()
    }

    private var content: FigureContent? = FigureContent("<img>", FigureKind.BITMAP, false)
    private var asked = 0
    private val copied = ArrayList<Image>()
    private val error = PseudoClass.getPseudoClass("error")

    /** Draws a 3 × 2 image with one half transparent blue pixel once [release]d, or throws [failure]. */
    private class FakeRasterizer : FigureRasterizer {
        @Volatile
        var release = CountDownLatch(0)

        @Volatile
        var failure: Exception? = null

        @Volatile
        var thread: Thread? = null

        val started = CountDownLatch(1)

        @Volatile
        var done = CountDownLatch(1)

        @Volatile
        var drawn = 0

        override fun rasterize(figure: FigureContent): BufferedImage {
            thread = Thread.currentThread()
            drawn++
            started.countDown()
            try {
                check(release.await(10, TimeUnit.SECONDS)) { "not released" }
                failure?.let { throw it }
                return BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB).apply { setRGB(2, 1, 0x800000ff.toInt()) }
            } finally {
                done.countDown()
            }
        }
    }

    private val rasterizer = FakeRasterizer()

    private fun <T> fx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T> { read() }.get()

    private fun show(
        robot: FxRobot,
        drawing: FigureRasterizer = rasterizer,
        clipboard: (Image) -> Unit = { copied += it },
    ): FigureCopyControls {
        val controls =
            fx {
                FigureCopyControls({
                    asked++
                    content
                }, drawing, clipboard)
            }
        robot.interact { container.children.setAll(controls.node) }
        return controls
    }

    private fun FigureCopyControls.click(robot: FxRobot) = robot.interact { button.fire() }

    private fun FigureCopyControls.text() = fx { message.text }

    private fun FigureCopyControls.failed() = fx { error in message.pseudoClassStates }

    private fun FigureCopyControls.icon() = fx { (button.graphic as? FontIcon)?.iconCode }

    private fun FigureCopyControls.disabled() = fx { button.isDisable }

    private fun FigureCopyControls.awaitMessage() {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { text().isNotEmpty() }
    }

    /** Lets the drawing end and waits until its result has been handled on the FX thread. */
    private fun finish() {
        rasterizer.release.countDown()
        assertTrue(rasterizer.done.await(10, TimeUnit.SECONDS), "not drawn")
        // The result is posted after the drawing returns: wait for the thread to end.
        assertTrue(checkNotNull(rasterizer.thread).join(Duration.ofSeconds(10)), "the thread did not end")
        WaitForAsyncUtils.waitForFxEvents()
    }

    @Test
    fun `starts with the copy icon, no message and no focus`(robot: FxRobot) {
        val controls = show(robot)

        assertEquals("", controls.text())
        assertFalse(fx { controls.message.isManaged })
        assertEquals(MaterialDesignC.CONTENT_COPY, controls.icon())
        val shortcut = KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN).displayText
        assertEquals("Copy Image ($shortcut)", fx { controls.button.tooltip?.text })
        assertFalse(fx { controls.button.isFocusTraversable })
        // The looks of Copy Formatted: the toolbar's button and the muted message.
        assertTrue(fx { controls.button.styleClass.containsAll(listOf("fold-button", "preview-copy-image")) })
        assertTrue(fx { "preview-copy-message" in controls.message.styleClass })
        assertEquals(Pos.CENTER_LEFT, fx { (controls.node as HBox).alignment })
    }

    @Test
    fun `a success after a failure drops the failure look`(robot: FxRobot) {
        rasterizer.failure = IOException("oops")
        val controls = show(robot)
        controls.click(robot)
        controls.awaitMessage()
        rasterizer.failure = null

        controls.click(robot)
        controls.awaitMessage()

        assertEquals("Copied", controls.text())
        assertFalse(controls.failed())
    }

    @Test
    fun `a failure is logged, as a warning for a problem of the figure and as an error else`(robot: FxRobot) {
        LogCapture(FigureCopyControls::class.java.name).use { log ->
            val controls = show(robot)
            controls.click(robot)
            controls.awaitMessage()
            assertEquals(emptyList(), log.lines.toList(), "a success is logged")

            for (failure in listOf(IOException("expected"), IllegalStateException("a bug"))) {
                rasterizer.failure = failure
                controls.click(robot)
                controls.awaitMessage()
            }

            assertEquals(listOf(Level.WARNING, Level.SEVERE), log.lines.map { it.first })
            assertEquals(listOf("expected", "a bug"), log.thrown.map { it.message })
        }
    }

    @Test
    fun `a click copies the drawn image off the FX thread and shows Copied`(robot: FxRobot) {
        val controls = show(robot)

        controls.click(robot)
        controls.awaitMessage()

        val image = copied.single()
        assertEquals(3.0 to 2.0, image.width to image.height)
        assertEquals(0x800000ff.toInt(), image.pixelReader.getArgb(2, 1))
        assertEquals(0, image.pixelReader.getArgb(0, 0))
        assertEquals("sluide-copy-image", rasterizer.thread?.name)
        assertEquals("Copied", controls.text())
        assertEquals(MaterialDesignC.CHECK, controls.icon())
        assertFalse(controls.failed())
        assertFalse(controls.disabled())
        assertEquals(Animation.Status.RUNNING, fx { controls.pause.status })
    }

    @Test
    fun `the message goes away when the pause of three seconds ends`(robot: FxRobot) {
        val controls = show(robot)
        controls.click(robot)
        controls.awaitMessage()
        assertEquals(3.0, controls.pause.duration.toSeconds())

        robot.interact {
            controls.pause.stop()
            controls.pause.onFinished.handle(ActionEvent())
        }

        assertEquals("", controls.text())
        assertEquals(MaterialDesignC.CONTENT_COPY, controls.icon())
        assertNull(fx { controls.message.tooltip })
    }

    @Test
    fun `while a copy runs the button is disabled and a second copy is ignored`(robot: FxRobot) {
        rasterizer.release = CountDownLatch(1)
        val controls = show(robot)

        controls.click(robot)
        assertTrue(rasterizer.started.await(10, TimeUnit.SECONDS), "not started")
        assertTrue(controls.disabled())
        assertEquals("", controls.text())
        robot.interact { controls.copy() }
        finish()

        assertEquals(1, asked)
        assertEquals(1, rasterizer.drawn)
        assertEquals(1, copied.size)
        assertFalse(controls.disabled())
    }

    @Test
    fun `a failure copies nothing and says why`(robot: FxRobot) {
        rasterizer.failure = IOException("too large (9000 × 100 px)")
        val controls = show(robot)

        controls.click(robot)
        controls.awaitMessage()

        assertTrue(copied.isEmpty())
        assertEquals("Not copied: too large (9000 × 100 px)", controls.text())
        assertEquals("Not copied: too large (9000 × 100 px)", fx { controls.message.tooltip?.text })
        assertTrue(controls.failed())
        assertEquals(MaterialDesignC.CONTENT_COPY, controls.icon())
        assertFalse(controls.disabled())
    }

    @Test
    fun `an unexpected error is told too`(robot: FxRobot) {
        rasterizer.failure = IllegalStateException()
        val controls = show(robot)

        controls.click(robot)
        controls.awaitMessage()

        assertEquals("Not copied: IllegalStateException", controls.text())
        assertFalse(controls.disabled())
    }

    @Test
    fun `without content there is nothing to copy`(robot: FxRobot) {
        content = null
        val controls = show(robot)

        controls.click(robot)

        assertEquals("Not copied: nothing to copy", controls.text())
        assertTrue(controls.failed())
        assertEquals(0, rasterizer.drawn)
        assertTrue(copied.isEmpty())
        assertFalse(controls.disabled())
    }

    @Test
    fun `a clipboard that refuses is told`(robot: FxRobot) {
        val controls = show(robot, clipboard = { throw IllegalStateException("clipboard busy") })

        controls.click(robot)
        controls.awaitMessage()

        assertEquals("Not copied: clipboard busy", controls.text())
        assertFalse(controls.disabled())
    }

    @Test
    fun `the next click takes the message away`(robot: FxRobot) {
        val controls = show(robot)
        controls.click(robot)
        controls.awaitMessage()
        rasterizer.release = CountDownLatch(1)

        controls.click(robot)

        assertEquals("", controls.text())
        rasterizer.release.countDown()
    }

    @Test
    fun `clear takes the message away`(robot: FxRobot) {
        val controls = show(robot)
        controls.click(robot)
        controls.awaitMessage()

        robot.interact { controls.clear() }

        assertEquals("", controls.text())
        assertEquals(MaterialDesignC.CONTENT_COPY, controls.icon())
        assertEquals(Animation.Status.STOPPED, fx { controls.pause.status })
    }

    @Test
    fun `after a clear during a copy the image is still copied, without a message`(robot: FxRobot) {
        rasterizer.release = CountDownLatch(1)
        val controls = show(robot)
        controls.click(robot)

        robot.interact { controls.clear() }
        assertTrue(controls.disabled(), "clear stopped the copy")
        finish()

        assertEquals(1, copied.size)
        assertEquals("", controls.text())
        assertFalse(controls.disabled())
    }

    @Test
    fun `an earlier copy that ends after a later one of other controls does not replace it`(robot: FxRobot) {
        rasterizer.release = CountDownLatch(1)
        val earlier = show(robot)
        earlier.click(robot)
        // As of a view opened after the first one was closed.
        val later = show(robot, FakeRasterizer(), clipboard = { copied += WritableImage(9, 9) })
        later.click(robot)
        later.awaitMessage()

        finish()

        assertEquals(listOf(9.0), copied.map { it.width })
        assertEquals("", earlier.text(), "it says nothing, as it is not on the clipboard")
        assertFalse(earlier.disabled())
        assertEquals("Copied", later.text())

        // The next one is the last again.
        earlier.click(robot)
        earlier.awaitMessage()
        assertEquals(listOf(9.0, 3.0), copied.map { it.width })
    }

    @Test
    fun `an earlier copy is kept if a later one fails, and replaced if that ends after it`(robot: FxRobot) {
        rasterizer.release = CountDownLatch(1)
        val earlier = show(robot)
        earlier.click(robot)
        val failing = FakeRasterizer().also { it.failure = IOException("too large") }
        val later = show(robot, failing)
        later.click(robot)
        later.awaitMessage()
        finish()
        assertEquals(listOf(3.0), copied.map { it.width })
        assertEquals("Copied", earlier.text())

        val slow = FakeRasterizer().also { it.release = CountDownLatch(1) }
        val last = show(robot, slow, clipboard = { copied += WritableImage(9, 9) })
        earlier.click(robot)
        last.click(robot)
        earlier.awaitMessage()
        slow.release.countDown()
        last.awaitMessage()
        assertEquals(listOf(3.0, 3.0, 9.0), copied.map { it.width })
    }

    @Test
    fun `an earlier copy that fails after a later one says why`(robot: FxRobot) {
        rasterizer.release = CountDownLatch(1)
        rasterizer.failure = IOException("too large")
        val earlier = show(robot)
        earlier.click(robot)
        val later = show(robot, FakeRasterizer())
        later.click(robot)
        later.awaitMessage()

        finish()

        assertEquals("Not copied: too large", earlier.text())
    }

    @Test
    fun `the drawn figure arrives on the system clipboard`(robot: FxRobot) {
        content =
            FigureContent(
                "<svg viewBox=\"0 0 20 10\"><rect width=\"10\" height=\"10\" fill=\"red\"/></svg>",
                FigureKind.DRAWING,
                false,
            )
        val controls = fx { FigureCopyControls({ content }) }
        robot.interact {
            container.children.setAll(controls.node)
            // A sentinel: what an earlier test left must not pass for this copy.
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("sentinel") })
        }

        controls.click(robot)
        controls.awaitMessage()

        assertEquals("Copied", controls.text())
        val image = assertNotNull(fx { Clipboard.getSystemClipboard().image })
        assertEquals(40.0 to 20.0, image.width to image.height)
        assertEquals(0xffff0000.toInt(), fx { image.pixelReader.getArgb(5, 5) })
        assertEquals(0xffffffff.toInt(), fx { image.pixelReader.getArgb(30, 5) })
    }
}
