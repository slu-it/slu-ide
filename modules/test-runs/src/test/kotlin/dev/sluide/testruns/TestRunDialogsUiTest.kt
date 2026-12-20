package dev.sluide.testruns

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.testruns.process.FakeTestProcess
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
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

// UI tests: an Alert needs the toolkit and a scene for its default button, its focus and Enter; the window's default
// dispatch is Platform.runLater.
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class TestRunDialogsUiTest {
    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(StackPane(), 300.0, 200.0)
        stage.show()
    }

    /** Shows [alert] (built on the FX thread), checks that Cancel is the default and focused, and presses Enter. */
    private fun enterOn(
        robot: FxRobot,
        build: () -> Alert,
    ): Alert {
        lateinit var alert: Alert
        robot.interact {
            alert = build()
            alert.show()
        }
        robot.interact {
            val cancel = alert.dialogPane.lookupButton(ButtonType.CANCEL) as Button
            assertTrue(cancel.isDefaultButton)
            assertSame(cancel, alert.dialogPane.scene.focusOwner)
            // Enter fires the default button through the scene's accelerator.
            alert.dialogPane.scene.accelerators
                .getValue(KeyCodeCombination(KeyCode.ENTER))
                .run()
        }
        return alert
    }

    private fun Alert.buttonTexts() = buttonTypes.map { (dialogPane.lookupButton(it) as Button).text }

    @Test
    fun `the unsaved question for one file offers its saved version, Cancel is the default and Enter cancels`(
        robot: FxRobot,
    ) {
        val alert = enterOn(robot) { unsavedAlert("lib.rs has unsaved changes.", "Test", 1, stage) }

        robot.interact {
            assertSame(stage, alert.owner)
            assertEquals("Run Tests", alert.title)
            assertNull(alert.headerText)
            assertEquals("lib.rs has unsaved changes.", alert.contentText)
            assertEquals(listOf("Save and Test", "Test Saved Version", "Cancel"), alert.buttonTexts())
            assertFalse((alert.dialogPane.lookupButton(alert.buttonTypes.first()) as Button).isDefaultButton)
            assertEquals(ButtonType.CANCEL, alert.result)
            assertFalse(alert.isShowing)
        }
    }

    @Test
    fun `the unsaved question before a run of another verb is titled by it`(robot: FxRobot) {
        val alert = enterOn(robot) { unsavedAlert("main.rs has unsaved changes.", "Run", 1, stage) }

        robot.interact {
            assertEquals("Run", alert.title)
            assertEquals(listOf("Save and Run", "Run Saved Version", "Cancel"), alert.buttonTexts())
        }
    }

    @Test
    fun `the stop question's answer is Stop and Run, Cancel is the default and Enter keeps the run`(robot: FxRobot) {
        val question = "cargo test a is still running. Stop it and run cargo test b?"
        val alert = enterOn(robot) { stopAlert(question, stage) }

        robot.interact {
            assertSame(stage, alert.owner)
            assertEquals("Run Tests", alert.title)
            assertNull(alert.headerText)
            assertEquals(question, alert.contentText)
            assertEquals(listOf("Stop and Run", "Cancel"), alert.buttonTexts())
            assertFalse((alert.dialogPane.lookupButton(alert.buttonTypes.first()) as Button).isDefaultButton)
            assertEquals(ButtonType.CANCEL, alert.result)
            assertFalse(alert.isShowing)
        }
    }

    @Test
    fun `without a test's answers the window asks, Enter keeps the run, output reaches the state on the FX thread`(
        robot: FxRobot,
    ) {
        val processes = CopyOnWriteArrayList<FakeTestProcess>()
        val saved = CopyOnWriteArrayList<List<Path>>()
        lateinit var runs: TestRuns
        robot.interact {
            runs =
                TestRuns(BackgroundTasks.forTests {}, emptyMap()).apply {
                    startProcess = { _, _, _ -> FakeTestProcess().also { processes += it } }
                    unsavedUnder = { listOf(Path.of("/work/demo/src/lib.rs")) }
                    save = {
                        saved += it
                        true
                    }
                    dialogOwner = { stage }
                }
        }

        // Not in interact: the question waits for its answer in a nested event loop of the FX thread.
        Platform.runLater { runs.run(request("cargo test a"), null) }
        var dialog = awaitDialog(robot)
        robot.interact {
            assertSame(stage, dialog.scene.window.let { (it as Stage).owner })
            (dialog.lookupButton(dialog.buttonTypes.first { it.text == "Test Saved Version" }) as Button).fire()
        }
        eventually(robot) { assertEquals(1, processes.size) }
        assertEquals(emptyList(), saved)
        processes.single().print("ok a\n")
        eventually(robot) {
            assertEquals(
                1,
                runs.state
                    .get()
                    .passed
                    .get(),
            )
        }

        robot.interact { runs.unsavedUnder = { emptyList() } }
        Platform.runLater { runs.run(request("cargo test b"), null) }
        dialog = awaitDialog(robot)
        robot.interact {
            assertSame(stage, (dialog.scene.window as Stage).owner)
            assertEquals("cargo test a is still running. Stop it and run cargo test b?", dialog.contentText)
            // Enter fires the default button through the scene's accelerator.
            dialog.scene.accelerators
                .getValue(KeyCodeCombination(KeyCode.ENTER))
                .run()
        }
        eventually(robot) { assertEquals(emptyList(), Window.getWindows().filter { it.scene?.root is DialogPane }) }
        assertEquals(1, processes.size)
        assertEquals(0, processes.first().stops)

        Platform.runLater { runs.run(request("cargo test b"), null) }
        dialog = awaitDialog(robot)
        robot.interact {
            (dialog.lookupButton(dialog.buttonTypes.first { it.text == "Stop and Run" }) as Button).fire()
        }
        eventually(robot) { assertEquals(2, processes.size) }
        assertEquals(1, processes.first().stops)
        robot.interact { runs.close() }
    }

    private fun request(label: String) =
        TestRunRequest(
            label = label,
            folder = Path.of("/work/demo"),
            commandLine = label,
            environment = emptyMap(),
            unsavedRoot = Path.of("/work/demo"),
            parser = {
                object : TestOutputParser {
                    override fun line(line: String) =
                        if (line.startsWith("ok ")) {
                            listOf(TestEvent.TestFinished(TestId("s", line.removePrefix("ok ")), TestStatus.PASSED))
                        } else {
                            emptyList()
                        }

                    override fun ended(exitCode: Int) = emptyList<TestEvent>()
                }
            },
            rerunFailed = null,
            navigate = null,
            resolveLink = { null },
        )

    /** The one question shown. */
    private fun awaitDialog(robot: FxRobot): DialogPane {
        lateinit var dialog: DialogPane
        eventually(robot) { dialog = Window.getWindows().mapNotNull { it.scene?.root as? DialogPane }.single() }
        return dialog
    }

    /** Waits until [assertion] holds on the FX thread, up to 20 s. */
    private fun eventually(
        robot: FxRobot,
        assertion: () -> Unit,
    ) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (true) {
            WaitForAsyncUtils.waitForFxEvents()
            var failure: Throwable? = null
            robot.interact { failure = runCatching(assertion).exceptionOrNull() }
            val error = failure ?: return
            if (System.nanoTime() > deadline) throw error
            Thread.sleep(50)
        }
    }
}
