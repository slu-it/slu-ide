package dev.sluide.games.common.ui

import javafx.geometry.Insets
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.layout.VBox
import javafx.scene.shape.Rectangle
import javafx.scene.text.Font
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The width a label gets from [fixedWidth] and [cutAtWidth]: how it follows its font, padding and graphic, and the
 * tooltip of a cut label. They need a scene for the font and the layout bounds. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ToolbarLabelsUiTest {
    private lateinit var root: VBox

    @Start
    fun start(stage: Stage) {
        root = VBox()
        stage.scene = Scene(root, 400.0, 300.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(block).get()

    private fun fixed(): Label =
        Label().apply {
            fixedWidth("88:88:88")
            root.children += this
        }

    @Test
    fun `a fixed label has one width for minimum, preferred and maximum`() {
        val (min, pref, max) = fx { fixed().let { Triple(it.minWidth, it.prefWidth, it.maxWidth) } }

        assertTrue(pref > 0.0)
        assertEquals(pref, min)
        assertEquals(pref, max)
    }

    @Test
    fun `a bigger font widens the label`() {
        val (before, after) =
            fx {
                val label = fixed()
                val before = label.prefWidth
                label.font = Font.font(30.0)
                before to label.prefWidth
            }

        assertTrue(after > before * 1.5, "$before -> $after")
    }

    @Test
    fun `padding widens the label by its left and right`() {
        val (before, after) =
            fx {
                val label = fixed()
                val before = label.prefWidth
                label.padding = Insets(0.0, 7.0, 0.0, 3.0)
                before to label.prefWidth
            }

        assertEquals(before + 10.0, after)
    }

    @Test
    fun `the graphic's width and gap count, and only the current graphic's`() {
        val widths =
            fx {
                val label = fixed()
                val none = label.prefWidth
                val first = Rectangle(20.0, 10.0)
                label.graphic = first
                val withFirst = label.prefWidth
                first.width = 30.0
                val grown = label.prefWidth
                val second = Rectangle(40.0, 10.0)
                label.graphic = second
                val withSecond = label.prefWidth
                first.width = 100.0
                val oldGrown = label.prefWidth
                second.width = 50.0
                listOf(none, withFirst, grown, withSecond, oldGrown, label.prefWidth)
            }

        val gap = 4.0
        val none = widths[0]
        assertEquals(
            listOf(none + 20 + gap, none + 30 + gap, none + 40 + gap, none + 40 + gap, none + 50 + gap),
            widths.drop(1),
        )
    }

    @Test
    fun `a label cut at its width keeps no minimum, one maximum and a tooltip while it has a text`() {
        val seen =
            fx {
                val label =
                    Label().apply {
                        cutAtWidth("Score: 88,888")
                        root.children += this
                    }
                val shape = Triple(label.minWidth, label.prefWidth, label.maxWidth)
                label.text = "Score: 1"
                val shown = label.tooltip?.text
                label.text = ""
                val empty = label.tooltip
                label.text = "Score: 2"
                label.text = null
                shape to listOf(shown, empty, label.tooltip)
            }

        val (min, pref, max) = seen.first
        assertEquals(0.0, min)
        assertTrue(pref > 0.0)
        assertEquals(pref, max)
        assertEquals("Score: 1", seen.second[0])
        assertNull(seen.second[1])
        assertNull(seen.second[2])
    }
}
