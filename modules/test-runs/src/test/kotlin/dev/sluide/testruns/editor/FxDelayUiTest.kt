package dev.sluide.testruns.editor

import javafx.application.Platform
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** The delay the editors' rescans wait. A UI test: the delay passes on the JavaFX toolkit's pulses. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FxDelayUiTest {
    @Test
    fun `the action runs on the FX thread once the delay passed`(robot: FxRobot) {
        val ran = CompletableFuture<Boolean>()
        val started = TimeSource.Monotonic.markNow()

        robot.interact { fxDelay(300.milliseconds) { ran.complete(Platform.isFxApplicationThread()) } }

        assertEquals(true, ran.get(10, TimeUnit.SECONDS), "on the FX thread")
        // Some room for the pulse the animation starts at.
        assertTrue(started.elapsedNow() >= 250.milliseconds, "after ${started.elapsedNow()}")
    }

    @Test
    fun `a closed handle never runs the action`(robot: FxRobot) {
        var ran = false
        val later = CompletableFuture<Unit>()

        robot.interact {
            fxDelay(100.milliseconds) { ran = true }.close()
            // Its end is the signal that the first one's time is over.
            fxDelay(300.milliseconds) { later.complete(Unit) }
        }
        later.get(10, TimeUnit.SECONDS)

        robot.interact { assertFalse(ran) }
    }
}
