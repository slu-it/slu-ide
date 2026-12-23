package dev.sluide.editors.preview

import dev.sluide.editors.preview.FigureSamples.PNG_3X2
import dev.sluide.editors.preview.FigureSamples.corners
import dev.sluide.editors.preview.OpenFigureView.Companion.FIGURE
import javafx.event.Event
import javafx.event.EventHandler
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.image.Image
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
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
 * Copying the maximized figure (ADR 0219): which one, and when there is none. Needs a display: the page of the view says
 * what it shows, and its keys need a scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FigureViewCopyUiTest {
    private val container = StackPane()
    private lateinit var opened: OpenFigureView
    private val view get() = opened.view
    private val page get() = opened.page

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 600.0, 420.0)
        // The stage is another test's too, which may have changed its size.
        stage.sizeToScene()
        stage.show()
    }

    private fun open(
        content: FigureContent,
        copies: Boolean = true,
    ) {
        opened = OpenFigureView(container, content, copies)
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** The width at 100% that the page has for the shown figure. */
    private fun naturalWidth() = (page.script("parseFloat($FIGURE.getAttribute('data-width'))") as Number).toDouble()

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

    @ParameterizedTest
    @EnumSource(names = ["C", "INSERT"])
    fun `Shortcut with C or Insert copies the figure`(key: KeyCode) {
        open(corners(300, 200).let { FigureContent(it.html, it.kind, true) })
        fx { Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("before") }) }

        assertTrue(fire(view.closeButton, keyPress(key)))
        page.until { fx { assertNotNull(view.copy).message.text } == "Copied" }

        val image = fx<Image?> { Clipboard.getSystemClipboard().image }
        assertEquals(600.0 to 400.0, image?.let { it.width to it.height })

        // An update of the same figure leaves what was said about the copy, another figure does not.
        fx { view.show(corners(300, 210), keepZoom = true) }
        assertEquals("Copied", fx { view.copy?.message?.text })
        fx { view.show(corners(300, 220)) }
        assertEquals("", fx { view.copy?.message?.text })
    }

    @Test
    fun `while the next figure loads the shown one is copied`() {
        fun copied(): Pair<Double, Double>? {
            fx { Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("before") }) }
            fire(view.webView, keyPress(KeyCode.C))
            runCatching { page.until { fx { assertNotNull(view.copy).message.text } == "Copied" } }
            return fx<Image?> { Clipboard.getSystemClipboard().image }?.let { it.width to it.height }
        }
        HeldImageServer(PNG_3X2).use { server ->
            open(corners(300, 200))
            // Two steps: the first is never shown.
            fx { view.show(FigureContent(server.image, FigureKind.BITMAP, false)) }
            fx { view.show(FigureContent(server.image.replace(".png", ".png?2"), FigureKind.BITMAP, false)) }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS))
            assertEquals(600.0 to 400.0, copied(), "the shown one, twice its size")

            server.release()
            page.until { naturalWidth() == 3.0 }
            assertEquals(3.0 to 2.0, copied())
        }
    }

    @Test
    fun `nothing is copied before the first figure has loaded`(robot: FxRobot) {
        HeldImageServer(PNG_3X2).use { server ->
            lateinit var view: FigureView
            robot.interact {
                view = FigureView(false, true, {}, {}) {}
                container.children.setAll(view.node)
                view.show(FigureContent(server.image, FigureKind.BITMAP, false))
            }
            assertTrue(server.requested.await(10, TimeUnit.SECONDS))
            robot.interact { assertNotNull(view.copy).copy() }
            assertEquals("Not copied: nothing to copy", fx { view.copy?.message?.text })
        }
    }

    /** Either could be WebKit's own copy, whichever this platform's shortcut is. */
    @ParameterizedTest
    @EnumSource(names = ["C", "INSERT"])
    fun `the copy keys go no further with Control nor with Command`(key: KeyCode) {
        open(corners(300, 200), copies = false)

        fun press(
            control: Boolean,
            meta: Boolean,
        ) = fire(view.closeButton, KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, control, false, meta))

        assertTrue(press(control = true, meta = false), "Control")
        assertTrue(press(control = false, meta = true), "Command")
        assertFalse(press(control = false, meta = false), "the key alone")
    }

    /** WebKit must not get the keys either: its own copy ends the whole process when nothing is selected. */
    @ParameterizedTest
    @EnumSource(names = ["C", "INSERT"])
    fun `without copies there is no button, and the key copies nothing and goes no further`(key: KeyCode) {
        open(corners(2000, 1000), copies = false)
        assertNull(view.copy)
        assertEquals(emptySet(), fx { view.node.lookupAll(".preview-copy-image") })
        fx { Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString("before") }) }

        assertTrue(fire(view.closeButton, keyPress(key)), "consumed in the bar")
        assertTrue(fire(view.webView, keyPress(key)), "consumed before the page")
        assertEquals("before", fx { Clipboard.getSystemClipboard().string })

        fx { view.close() }
        assertNull(fx { view.content })
    }
}
