package dev.sluide.editors.rust

import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.CargoToolchains
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The spec as Spring builds it: its constructor hands the window's [CargoToolchains] to the session, and the restart
 * after a forget reaches the server on the real FX thread (`Platform.runLater`), which only a scene's toolkit has.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class RustAnalyzerSpecWiringUiTest {
    @TempDir
    lateinit var dir: Path

    @Start
    fun start(stage: Stage) = Unit

    @Test
    fun `a forget of the window's toolchains restarts the server once on the FX thread`(robot: FxRobot) {
        val fakes = RustFakes(dir)
        val toolchains = CargoToolchains(CargoSettings(fakes.store))
        val spec = RustAnalyzerSpec(fakes.installer(), fakes.settings, toolchains)
        val access = RecordingAccess()
        val extension = spec.sessionExtension(dir, access)

        toolchains.forget()

        val deadline = System.nanoTime() + 30_000_000_000L
        while (access.restarts.isEmpty() && System.nanoTime() < deadline) {
            robot.interact { }
        }
        robot.interact { }
        assertTrue(access.restarts.isNotEmpty(), "no restart")
        assertEquals(1, access.restarts.size)
        // Closing hands every subscription back: the handle the toolchains gave must be there to close.
        extension.close()
        toolchains.forget()
        robot.interact { }
        assertEquals(1, access.restarts.size, "a closed session restarts nothing")
    }
}
