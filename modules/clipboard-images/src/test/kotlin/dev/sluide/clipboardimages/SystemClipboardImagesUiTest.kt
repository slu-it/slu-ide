package dev.sluide.clipboardimages

import javafx.scene.image.WritableImage
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Needs the JavaFX toolkit and the system clipboard, which exist only with it. Needs a display, see `uiTest`. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class SystemClipboardImagesUiTest {
    @Start
    fun start(stage: Stage) {
        // The extension only starts the toolkit; no window is needed.
    }

    @Test
    fun `an image on the clipboard is read as its size and pixels, none once it is cleared`(robot: FxRobot) {
        val image = WritableImage(3, 2)
        image.pixelWriter.setArgb(0, 0, 0xFFFF0000.toInt())
        image.pixelWriter.setArgb(1, 0, 0xFF0000FF.toInt())
        image.pixelWriter.setArgb(2, 0, 0xFF00FF00.toInt())
        image.pixelWriter.setArgb(0, 1, 0xFFFFFFFF.toInt())
        image.pixelWriter.setArgb(1, 1, 0xFF000000.toInt())
        image.pixelWriter.setArgb(2, 1, 0xFF123456.toInt())
        var has = false
        var read: ClipboardImage? = null
        robot.interact {
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putImage(image) })
            has = SystemClipboardImages.hasImage()
            read = SystemClipboardImages.image()
        }
        assertTrue(has)
        val pixels = assertNotNull(read)
        assertEquals(3, pixels.width)
        assertEquals(2, pixels.height)
        assertEquals(
            listOf(0xFFFF0000, 0xFF0000FF, 0xFF00FF00, 0xFFFFFFFF, 0xFF000000, 0xFF123456).map { it.toInt() },
            pixels.argb.toList(),
        )

        var hasAfter = true
        var readAfter: ClipboardImage? = pixels
        robot.interact {
            Clipboard.getSystemClipboard().clear()
            hasAfter = SystemClipboardImages.hasImage()
            readAfter = SystemClipboardImages.image()
        }
        assertFalse(hasAfter)
        assertNull(readAfter)
    }
}
