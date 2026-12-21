package dev.sluide.dockersandbox.ask

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.dockersandbox.FakeTerminalProgram
import dev.sluide.editors.area.EditorTab
import javafx.beans.property.SimpleStringProperty
import javafx.scene.Group
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.util.WaitForAsyncUtils
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The production delivery ([promptDelivery]) with its real quiet period, which waits on the toolkit's animation pulses
 * ([fxLater]); a unit test has no toolkit. The logic is tested in `PromptDeliveryTest`.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PromptDeliveryUiTest {
    private fun tab(name: String) =
        object : EditorTab {
            override val title = SimpleStringProperty(name)
            override val tooltip = name
            override val content = Group()
        }

    private val ready = recordedScreen("c1-lifecycle", "idle title seen ok=True")

    private fun readyProgram() = FakeTerminalProgram(ready.title, ready.bracketedPaste, ready.lines)

    @Test
    fun `pastes after the quiet period, and not once dropped`(robot: FxRobot) {
        val tasks = BackgroundTasks.forTests()
        val dropped = readyProgram()
        val program = readyProgram()
        var startedAt = 0L
        robot.interact {
            startedAt = System.nanoTime()
            promptDelivery(tasks).apply { deliver(tab("Docker Sandbox 1"), { dropped }, "dropped") }.close()
            promptDelivery(tasks).deliver(tab("Docker Sandbox 2"), { program }, "prompt")
        }

        // Polled on the FX thread, where the program is read, with a deadline.
        val deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        while (WaitForAsyncUtils.asyncFx<Boolean> { program.pastes.isEmpty() }.get()) {
            assertTrue(System.nanoTime() < deadline, "pasted")
            Thread.sleep(10)
        }
        val elapsed = Duration.ofNanos(System.nanoTime() - startedAt)
        // The dropped one was due in the same pulse, before the other: once this ran, it would have pasted too.
        robot.interact {
            assertEquals(listOf("prompt"), program.pastes)
            assertEquals(emptyList(), dropped.pastes)
        }
        // A pulse may have begun up to a frame before the call; 100 ms is far more than a frame.
        assertTrue(elapsed >= Duration.ofMillis(200), "pasted after $elapsed, the quiet period is 300 ms")
    }
}
