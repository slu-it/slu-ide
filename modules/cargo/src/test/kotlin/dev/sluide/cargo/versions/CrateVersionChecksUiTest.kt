package dev.sluide.cargo.versions

import dev.sluide.backgroundtasks.BackgroundTasks
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.DialogPane
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The production constructor of the window's checks: its FX and background seams are the real ones (the toolkit's
 * `runLater` and a named virtual thread). The manifest names no crate, so no request is made.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class CrateVersionChecksUiTest {
    private lateinit var shown: Stage

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(StackPane(), 100.0, 100.0)
        stage.show()
        shown = stage
    }

    @Test
    fun `the production alert of a check that answers no crate names the message and the owner, and ends with OK`(
        robot: FxRobot,
    ) {
        val checks = CrateVersionChecks(BackgroundTasks.forTests())
        // A name that is no crate name fails at once, without a request.
        val text = "[dependencies]\nx = { package = \"no crate name\", version = \"1\" }\n"

        robot.interact { checks.start(Path.of("/p/Cargo.toml"), text, shown) }

        var dialog: DialogPane? = null
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (dialog == null && System.nanoTime() < deadline) {
            robot.interact {
                dialog =
                    Window
                        .getWindows()
                        .filterIsInstance<Stage>()
                        .firstOrNull { it.isShowing && it.title == "Check Crate Versions" }
                        ?.scene
                        ?.root as? DialogPane
            }
        }
        val pane = checkNotNull(dialog) { "no alert showed" }
        robot.interact {
            assertEquals("Not a crate name.", pane.contentText)
            assertEquals(null, pane.headerText)
            assertEquals(shown, (pane.scene.window as Stage).owner)
            (pane.lookupButton(ButtonType.OK) as Button).fire()
        }
        awaitIdle(robot, checks)
    }

    /** A check whose crates all fail, telling [alerts] where it would show the alert. */
    private fun failingChecks(alerts: MutableList<Window?>) =
        CrateVersionChecks.forTests(
            BackgroundTasks.forTests(),
            lookup = { crates, _ -> crates.associateWith { IndexAnswer.Failed("Could not reach index.crates.io") } },
            showFailure = { owner, _ -> alerts += owner },
        )

    private fun awaitIdle(
        robot: FxRobot,
        checks: CrateVersionChecks,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (checks.running.get() && System.nanoTime() < deadline) robot.interact { }
        assertFalse(checks.running.get())
    }

    @Test
    fun `the failure alert shows in the owner window while it shows`(robot: FxRobot) {
        val alerts = CopyOnWriteArrayList<Window?>()
        val checks = failingChecks(alerts)

        robot.interact { checks.start(Path.of("/p/Cargo.toml"), "[dependencies]\nitoa = \"1\"\n", shown) }
        awaitIdle(robot, checks)
        robot.interact { }

        assertEquals(listOf<Window?>(shown), alerts.toList())
    }

    @Test
    fun `a window that no longer shows gets no failure alert`(robot: FxRobot) {
        val alerts = CopyOnWriteArrayList<Window?>()
        val checks = failingChecks(alerts)
        var hidden: Stage? = null
        robot.interact { hidden = Stage() }

        robot.interact { checks.start(Path.of("/p/Cargo.toml"), "[dependencies]\nitoa = \"1\"\n", hidden) }
        awaitIdle(robot, checks)
        robot.interact { }

        assertEquals(emptyList<Window?>(), alerts.toList(), "the owner was never shown")
    }

    @Test
    fun `a check of a manifest without crates runs on its own thread and frees the window on the FX thread`(
        robot: FxRobot,
    ) {
        val log = LinkedBlockingQueue<String>()
        val checks = CrateVersionChecks(BackgroundTasks.forTests { log += it })

        robot.interact { checks.start(Path.of("/p/Cargo.toml"), "[package]\nname = \"x\"\n") }

        assertNotNull(log.poll(10, TimeUnit.SECONDS), "the task started")
        var finished = false
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!finished && System.nanoTime() < deadline) {
            finished = log.poll(100, TimeUnit.MILLISECONDS)?.contains("finished in") == true
        }
        assertTrue(finished, "the background work ended the task")
        val idle = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (checks.running.get() && System.nanoTime() < idle) {
            robot.interact { }
        }
        assertFalse(checks.running.get(), "running was reset on the FX thread")
        robot.interact { checks.close() }
    }
}
