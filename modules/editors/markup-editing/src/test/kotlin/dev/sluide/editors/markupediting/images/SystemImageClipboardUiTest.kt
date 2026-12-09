package dev.sluide.editors.markupediting.images

import dev.sluide.editors.markupediting.systemClipboardText
import javafx.scene.image.WritableImage
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [SystemImageClipboard] and [systemClipboardText] on the system clipboard: text and image are told apart. Needs the
 * toolkit's clipboard.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class SystemImageClipboardUiTest {
    @Start
    fun start(stage: Stage) {}

    @AfterEach
    fun clear() {
        WaitForAsyncUtils.asyncFx { Clipboard.getSystemClipboard().clear() }.get()
    }

    private fun put(
        robot: FxRobot,
        text: Boolean,
        image: Boolean,
    ) = robot.interact {
        Clipboard.getSystemClipboard().setContent(
            ClipboardContent().apply {
                if (text) putString("some text")
                if (image) putImage(WritableImage(2, 3))
            },
        )
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    @Test
    fun `text only, image only and both are told apart`(robot: FxRobot) {
        put(robot, text = true, image = false)
        assertTrue(fx { SystemImageClipboard.hasText() })
        assertFalse(fx { SystemImageClipboard.hasImage() })
        assertNull(fx { SystemImageClipboard.image() })

        put(robot, text = false, image = true)
        assertFalse(fx { SystemImageClipboard.hasText() })
        assertTrue(fx { SystemImageClipboard.hasImage() })
        val image = assertNotNull(fx { SystemImageClipboard.image() })
        assertEquals(2, image.width)
        assertEquals(3, image.height)

        put(robot, text = true, image = true)
        assertTrue(fx { SystemImageClipboard.hasText() })
        assertTrue(fx { SystemImageClipboard.hasImage() })
    }

    @Test
    fun `the clipboard's plain text is read as it is, none without text`(robot: FxRobot) {
        put(robot, text = true, image = false)
        assertEquals("some text", fx { systemClipboardText() })

        put(robot, text = false, image = true)
        assertNull(fx { systemClipboardText() })
    }
}
