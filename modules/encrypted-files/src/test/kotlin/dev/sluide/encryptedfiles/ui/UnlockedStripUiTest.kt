package dev.sluide.encryptedfiles.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.groupContents
import dev.sluide.encryptedfiles.SluencFailure
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.Callable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The strip above an unlocked tab: its feature groups and its message's width (ADR 0207). Needs a display. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class UnlockedStripUiTest {
    private lateinit var strip: UnlockedStrip

    @Start
    fun start(stage: Stage) {
        strip = UnlockedStrip(onLock = {}, onChangePassword = {})
        stage.scene = Scene(StackPane(strip.node), 900.0, 100.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    private fun groupOf(node: Node): Node? = generateSequence(node) { it.parent }.firstOrNull { it is ToolbarGroup }

    @Test
    fun `the strip is a state group, a message group and a group of Change Password and Lock`() {
        val groups = fx { (strip.node.leading + strip.node.trailing).map { it as? ToolbarGroup } }

        assertEquals(3, groups.size)
        assertEquals(
            listOf(listOf("encrypted-strip-state"), listOf("encrypted-strip-message"), emptyList()),
            fx { strip.node.groupContents("encrypted-strip-state", "encrypted-strip-message") },
        )
        val holders = fx { listOf(strip.lockButton, strip.changePasswordButton).map { groupOf(it) } }
        assertEquals(listOf<Node?>(groups[2], groups[2]), holders, "Change Password and Lock share the last group")
    }

    @Test
    fun `a changing message keeps the toolbar's width, has one tooltip while it shows and none otherwise`(
        robot: FxRobot,
    ) {
        robot.interact { strip.show("Short") }
        val tooltip = fx { strip.message.tooltip }
        val shown = fx { strip.node.prefWidth(-1.0) }

        robot.interact { strip.show("Could not save: " + "a very long reason ".repeat(30)) }
        assertEquals(shown, fx { strip.node.prefWidth(-1.0) }, "the toolbar's width with a long message")
        assertEquals(0.0, fx { strip.message.minWidth }, "the message may shrink with the row")
        assertSame(tooltip, fx { strip.message.tooltip }, "one tooltip for the label")
        assertEquals(fx { strip.message.text }, fx { strip.message.tooltip.text }, "the tooltip has the whole text")

        robot.interact { strip.show(null) }
        assertNull(fx { strip.message.tooltip })
    }

    @Test
    fun `the message label is as wide as the widest regular warning in its font, padding included`() {
        val expected =
            fx {
                val widest =
                    javafx.scene.text
                        .Text(changedOnDiskWarning(SluencFailure.KEY_MISMATCH))
                        .also { it.font = strip.message.font }
                Math.ceil(widest.layoutBounds.width + strip.message.insets.left + strip.message.insets.right + 1)
            }
        assertEquals(expected, fx { strip.message.prefWidth })
    }
}
