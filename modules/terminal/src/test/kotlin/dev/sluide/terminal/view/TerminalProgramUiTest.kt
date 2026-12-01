package dev.sluide.terminal.view

import dev.sluide.settings.FontSettings
import dev.sluide.settings.SettingsStore
import dev.sluide.terminal.TerminalProgram
import dev.sluide.terminal.Terminals
import dev.sluide.terminal.settings.TerminalScrollSettings
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * What other modules see of the program in a terminal tab ([Terminals.program]), with real commands in a pty that print
 * the escape sequences. Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class TerminalProgramUiTest {
    @TempDir
    lateinit var dir: Path

    @TempDir
    lateinit var settingsDir: Path

    private val store by lazy { SettingsStore(settingsDir.resolve("settings.properties")) }

    /** `/bin/sh` with the settings folder as home, so the user's startup files do not interfere. */
    private val environment by lazy {
        System.getenv() + mapOf("SHELL" to "/bin/sh", "HOME" to settingsDir.toString())
    }
    private val terminalsHolder = lazy { newTerminals() }
    private val terminals by terminalsHolder
    private lateinit var root: StackPane

    private fun newTerminals() =
        Terminals(FontSettings(store, FontSettings.systemDefaults()), TerminalScrollSettings(store), environment)

    @AfterEach
    fun closeTerminals() {
        if (terminalsHolder.isInitialized()) terminals.close()
    }

    @Start
    fun start(stage: Stage) {
        root = StackPane()
        stage.scene = Scene(root, 800.0, 400.0)
        stage.show()
    }

    /** Runs [command] in a shown tab and returns the tab with its program. */
    private fun run(
        robot: FxRobot,
        command: String,
    ): Pair<TerminalTab, TerminalProgram> {
        lateinit var tab: TerminalTab
        var program: TerminalProgram? = null
        robot.interact {
            tab = terminals.open(dir, "Job 1", command) as TerminalTab
            root.children.setAll(tab.content)
            program = terminals.program(tab)
        }
        return tab to assertNotNull(program, "the program of an open tab")
    }

    /** Lets a command waiting in `read` go on: presses Enter in the tab's view. */
    private fun enter(
        robot: FxRobot,
        tab: TerminalTab,
    ) = robot.interact { pressEnter(tab) }

    /** On the FX thread. */
    private fun pressEnter(tab: TerminalTab) =
        Event.fireEvent(tab.view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))

    private fun eventually(assertion: () -> Unit) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (true) {
            WaitForAsyncUtils.waitForFxEvents()
            try {
                return assertion()
            } catch (e: AssertionError) {
                if (System.nanoTime() > deadline) throw e
                Thread.sleep(50)
            }
        }
    }

    @Test
    fun `the window title follows OSC 0 and OSC 2, decoded as UTF-8`(robot: FxRobot) {
        // ✳ as its UTF-8 bytes in octal, as a program prints it: a non-ASCII command argument would depend on the
        // test JVM's locale.
        val (tab, program) =
            run(
                robot,
                "printf '\\033]0;\\342\\234\\263 Claude Code\\007'; read x; printf '\\033]2;other\\007'; read y",
            )

        eventually { assertEquals("✳ Claude Code", program.windowTitle.value) }
        enter(robot, tab)
        eventually { assertEquals("other", program.windowTitle.value) }
    }

    @Test
    fun `bracketed paste follows the program turning it on and off`(robot: FxRobot) {
        val (tab, program) = run(robot, "printf '\\033[?2004h'; read x; printf '\\033[?2004l'; read y")

        eventually { assertTrue(program.bracketedPaste.value) }
        enter(robot, tab)
        eventually { assertFalse(program.bracketedPaste.value) }
    }

    @Test
    fun `the screen lines show the main screen, the alternate one while it is active, then the main one again`(
        robot: FxRobot,
    ) {
        val (tab, program) =
            run(
                robot,
                "printf 'main-42\\n'; read x; printf '\\033[?1049halt-42\\n'; read y; printf '\\033[?1049l'; read z",
            )

        eventually { assertTrue("main-42" in program.screenLines(), program.screenLines().toString()) }
        robot.interact { assertEquals(tab.view.session.buffer.height, program.screenLines().size, "one per row") }
        assertTrue(program.screenLines().all { it == it.trimEnd() }, "trailing blanks trimmed")
        enter(robot, tab)
        eventually {
            val lines = program.screenLines()
            assertTrue("alt-42" in lines && "main-42" !in lines, lines.toString())
        }
        enter(robot, tab)
        eventually {
            val lines = program.screenLines()
            assertTrue("main-42" in lines && "alt-42" !in lines, lines.toString())
        }
    }

    @Test
    fun `screen changes are coalesced into few calls, none after unsubscribing or closing the tab`(robot: FxRobot) {
        val (tab, program) = run(robot, "read x; seq 2000; read y")
        var calls = 0
        var unsubscribedCalls = 0
        robot.interact {
            program.onScreenChanged { calls++ }
            program.onScreenChanged { unsubscribedCalls++ }.unsubscribe()
        }

        // The FX thread waits until all output is in the buffer, so every change in it is reported while it is busy.
        robot.interact {
            pressEnter(tab)
            val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
            while ("2000" !in program.screenLines() && System.nanoTime() < deadline) Thread.sleep(10)
        }
        eventually { assertTrue(calls > 0, "called after output") }
        assertTrue(calls < 2000, "$calls calls for 2000 lines")
        assertEquals(0, unsubscribedCalls)

        val before = calls
        robot.interact {
            tab.dispose()
            (program as ProgramState).screenChanged()
        }
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(before, calls, "no call once the tab is closed")
    }

    @Test
    fun `paste sends the text like the terminal's Paste, bracketed while the program asks for it`(robot: FxRobot) {
        val (tab, program) = run(robot, "printf '\\033[?2004h'; echo ready; cat -v")
        eventually { assertTrue("ready" in program.screenLines() && program.bracketedPaste.value) }

        robot.interact { program.paste("a\nb") }
        enter(robot, tab)

        // Line breaks are sent as Enter (CR); cat -v shows the brackets' ESC as ^[.
        eventually {
            val lines = program.screenLines()
            assertTrue("^[[200~a" in lines && "b^[[201~" in lines, lines.toString())
        }
    }

    @Test
    fun `ended follows the command, and only this instance's open tabs have a program, the same each time`(
        robot: FxRobot,
    ) {
        val other = newTerminals()
        try {
            val (tab, program) = run(robot, "read x")
            lateinit var foreign: TerminalTab
            robot.interact {
                foreign = other.open(dir, "Job 2", "true") as TerminalTab
                assertFalse(program.ended.value)
                assertSame(program, terminals.program(tab))
                assertNull(terminals.program(foreign), "another Terminals' tab")
            }

            enter(robot, tab)
            eventually { assertTrue(program.ended.value) }
            robot.interact {
                tab.dispose()
                assertNull(terminals.program(tab), "closed")
            }
        } finally {
            other.close()
        }
    }
}
