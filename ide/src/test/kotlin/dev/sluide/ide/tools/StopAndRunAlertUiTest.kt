package dev.sluide.ide.tools

import javafx.application.Platform
import javafx.scene.Scene
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.DialogPane
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

// UI test: an Alert needs the toolkit and a scene for its default button, its focus and Enter.
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class StopAndRunAlertUiTest {
    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(StackPane(), 300.0, 200.0)
        stage.show()
    }

    @Test
    fun `the question names the tab, Cancel is the default and has the focus, and Enter answers no`(robot: FxRobot) {
        lateinit var alert: Alert
        robot.interact {
            alert = stopAndRunAlert("Run demo", stage)
            alert.show()
        }

        robot.interact {
            val cancel = alert.dialogPane.lookupButton(ButtonType.CANCEL) as Button
            val stop = alert.dialogPane.lookupButton(STOP_AND_RUN) as Button
            assertSame(stage, alert.owner)
            assertEquals("Run", alert.title)
            assertNull(alert.headerText)
            assertEquals("Run demo is still running. Stop it and run again?", alert.contentText)
            assertEquals(
                listOf("Stop and Run", "Cancel"),
                alert.buttonTypes.map {
                    (alert.dialogPane.lookupButton(it) as Button).text
                },
            )
            assertTrue(cancel.isDefaultButton)
            assertFalse(stop.isDefaultButton)
            assertSame(cancel, alert.dialogPane.scene.focusOwner)
            // Enter fires the default button through the scene's accelerator.
            alert.dialogPane.scene.accelerators
                .getValue(KeyCodeCombination(KeyCode.ENTER))
                .run()
            assertEquals(ButtonType.CANCEL, alert.result)
            assertFalse(stopAnswer(alert.result))
        }
    }

    /** Opens the question with [askToStop] as the window does (not in interact: it waits in a nested event loop). */
    private fun answered(
        robot: FxRobot,
        press: ButtonType,
    ): Boolean {
        val result = CompletableFuture<Boolean>()
        Platform.runLater { result.complete(askToStop(stage, "Run demo")) }
        val deadline = System.nanoTime() + 20_000_000_000L
        var pane: DialogPane? = null
        while (pane == null) {
            check(System.nanoTime() < deadline) { "no dialog" }
            WaitForAsyncUtils.waitForFxEvents()
            pane =
                WaitForAsyncUtils
                    .asyncFx<DialogPane?> {
                        Window
                            .getWindows()
                            .mapNotNull {
                                it.scene?.root as? DialogPane
                            }.firstOrNull { it.scene.window.isShowing }
                    }.get()
        }
        robot.interact { (pane.lookupButton(press) as Button).fire() }
        return result.get(20, TimeUnit.SECONDS)
    }

    @Test
    fun `asking is true only for Stop and Run`(robot: FxRobot) {
        assertTrue(answered(robot, STOP_AND_RUN))
        assertFalse(answered(robot, ButtonType.CANCEL))
    }
}
