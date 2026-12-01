package dev.sluide.terminal.view

import dev.sluide.childprocesses.ChildProcessLabel
import dev.sluide.childprocesses.ChildProcessLabels
import dev.sluide.editors.area.EditorTab
import dev.sluide.settings.FontArea
import dev.sluide.settings.FontSettings
import dev.sluide.settings.FontSpec
import dev.sluide.settings.SettingsStore
import dev.sluide.terminal.TerminalStartException
import dev.sluide.terminal.Terminals
import dev.sluide.terminal.settings.TerminalScrollSettings
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.image.WritableImage
import javafx.scene.input.Clipboard
import javafx.scene.input.DataFormat
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.ScrollEvent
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
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Runs the user's shell in a real terminal view. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class TerminalUiTest {
    @TempDir
    lateinit var dir: Path

    @TempDir
    lateinit var settingsDir: Path

    private val fontSettings by lazy {
        FontSettings(SettingsStore(settingsDir.resolve("settings.properties")), FontSettings.systemDefaults())
    }
    private val scrollSettings by lazy {
        TerminalScrollSettings(
            SettingsStore(settingsDir.resolve("settings.properties")),
        )
    }

    /** Whether the shells are the user's real login shell, with the real home folder (one test). */
    private var realShell = false

    /**
     * The environment of the shells: `/bin/sh` with the settings folder as home, so the user's startup files and prompt
     * do not interfere.
     */
    private val environment: Map<String, String>
        get() =
            if (realShell) {
                System.getenv()
            } else {
                System.getenv() + mapOf("SHELL" to "/bin/sh", "HOME" to settingsDir.toString())
            }
    private val terminalsHolder = lazy { Terminals(fontSettings, scrollSettings, environment) }
    private val terminals by terminalsHolder
    private lateinit var stage: Stage
    private lateinit var root: StackPane

    @AfterEach
    fun closeTerminals() {
        if (terminalsHolder.isInitialized()) terminals.close()
    }

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        root = StackPane()
        stage.scene = Scene(root, 800.0, 400.0)
        stage.show()
    }

    private fun open(robot: FxRobot): TerminalTab {
        lateinit var tab: TerminalTab
        robot.interact {
            tab = terminals.open(dir) as TerminalTab
            root.children.setAll(tab.content)
        }
        // Input typed before the prompt would share a line with it.
        eventually { assertTrue(tab.view.screenText().isNotBlank(), "a prompt") }
        return tab
    }

    /** Types [text] and presses Enter by firing key events at the view, which is what its handlers see. */
    private fun type(
        robot: FxRobot,
        view: TerminalView,
        text: String,
    ) = robot.interact {
        for (char in text) {
            val s = char.toString()
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_TYPED, s, "", KeyCode.UNDEFINED, false, false, false, false))
        }
        Event.fireEvent(view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
    }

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
    fun `a terminal tab runs the shell in the folder and shows its output`(robot: FxRobot) {
        realShell = true // the one test with the user's real login shell
        val tab = open(robot)
        assertEquals("Terminal 1", tab.title.value)
        assertSame(tab.view, tab.view.scene.focusOwner, "focused when shown")

        type(robot, tab.view, "cd . && pwd && echo answer-\$((40 + 2))")

        eventually {
            val lines = tab.view.screenText().lines()
            assertTrue(dir.toString() in lines, tab.view.screenText())
            assertTrue("answer-42" in lines, tab.view.screenText())
        }
    }

    /** Whether the canvas shows any of the green background `ESC[42m` paints. */
    private fun greenPainted(
        robot: FxRobot,
        view: TerminalView,
    ): Boolean {
        lateinit var image: WritableImage
        robot.interact { image = view.snapshot(null, null) }
        return (0 until image.height.toInt() step 4).any { y ->
            (0 until image.width.toInt() step 8).any { x ->
                image.pixelReader.getColor(x, y).let { it.green > 0.6 && it.red < 0.2 && it.blue < 0.2 }
            }
        }
    }

    @Test
    fun `output is drawn on the canvas`(robot: FxRobot) {
        val tab = open(robot)
        type(robot, tab.view, "printf '\\033[42m%80s\\033[0m\\n' ''")

        eventually { assertTrue(greenPainted(robot, tab.view), "a green background line is painted") }
    }

    @Test
    fun `a screen change that moves no cursor is painted too`(robot: FxRobot) {
        // Without echo, Enter prints nothing; erasing the screen (ESC[2J) changes only the buffer, not the cursor.
        lateinit var tab: TerminalTab
        robot.interact {
            tab =
                terminals.open(
                    dir,
                    "Job 1",
                    "stty -echo; printf '\\033[42m%80s\\033[0m' ''; read x; printf '\\033[2J'; read y",
                ) as TerminalTab
            root.children.setAll(tab.content)
        }
        eventually { assertTrue(greenPainted(robot, tab.view), "a green background line is painted") }

        robot.interact {
            Event.fireEvent(tab.view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }

        eventually { assertFalse(greenPainted(robot, tab.view), "the erased line is painted over") }
    }

    @Test
    fun `the cursor is filled while the terminal has the focus and outlined otherwise`(robot: FxRobot) {
        val tab = open(robot)
        val view = tab.view
        val other = Button("other")
        robot.interact { root.children.add(0, other) }

        /** Pixels much brighter than the background (text and the cursor), drawn on the FX thread. */
        fun brightPixels(): Int {
            val image = view.snapshot(null, null)
            return (0 until image.height.toInt()).sumOf { y ->
                (0 until image.width.toInt()).count { x -> image.pixelReader.getColor(x, y).brightness > 0.5 }
            }
        }

        // Repeated until the window has the focus: other test JVMs may show windows on the same display, and nodes only
        // count as focused in a focused window.
        eventually {
            var counts = emptyList<Int>()
            var focus = emptyList<Boolean>()
            robot.interact {
                stage.requestFocus()
                // Focus changes and snapshots in one go, so no shell output is drawn in between.
                view.requestFocus()
                val focused = brightPixels()
                val viewFocused = view.isFocused
                other.requestFocus()
                val unfocused = brightPixels()
                val viewUnfocused = !view.isFocused
                view.requestFocus()
                counts = listOf(focused, unfocused, brightPixels())
                focus = listOf(viewFocused, viewUnfocused, view.isFocused)
            }
            assertEquals(listOf(true, true, true), focus, "focus moved as requested")
            val (focused, unfocused, refocused) = counts
            assertTrue(unfocused < focused, "outlined cursor: $unfocused bright pixels, filled: $focused")
            assertEquals(focused, refocused, "filled again")
        }
    }

    @Test
    fun `dragging selects text that the copy shortcut puts on the clipboard`(robot: FxRobot) {
        val tab = open(robot)
        val view = tab.view
        type(robot, view, "clear; echo copy-\$((6 * 7))-please")
        eventually { assertTrue("copy-42-please" in view.screenText().lines()) }
        val row = view.screenText().lines().indexOf("copy-42-please")
        val cell = view.cell
        val y = (row + 0.5) * cell.height

        robot.interact {
            Clipboard.getSystemClipboard().clear()
            mouse(view, MouseEvent.MOUSE_PRESSED, 0.2 * cell.width, y)
            // Past the middle of the 7th character: the selection includes it.
            mouse(view, MouseEvent.MOUSE_DRAGGED, 6.6 * cell.width, y)
            val shortcut = !System.getProperty("os.name").lowercase().contains("mac")
            Event.fireEvent(
                view,
                KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.C, true, shortcut, false, !shortcut),
            )
        }

        robot.interact { assertEquals("copy-42", Clipboard.getSystemClipboard().string) }
    }

    @Test
    fun `text a program copies with OSC 52 lands on the clipboard`(robot: FxRobot) {
        val tab = open(robot)
        robot.interact { Clipboard.getSystemClipboard().clear() }

        type(robot, tab.view, "printf '\\033]52;c;%s\\a' b3NjLTUy")

        eventually {
            var copied: String? = null
            robot.interact { copied = Clipboard.getSystemClipboard().string }
            assertEquals("osc-52", copied)
        }
    }

    /** Runs `cat -v` after switching bracketed paste [on] or off, so the pasted bytes show up as text. */
    private fun catWithBracketedPaste(
        robot: FxRobot,
        on: Boolean,
    ): TerminalView {
        val view = open(robot).view
        type(robot, view, "clear; printf '\\033[?2004${if (on) "h" else "l"}'; echo ready; cat -v")
        eventually { assertTrue("ready" in view.screenText().lines(), view.screenText()) }
        robot.interact { Clipboard.getSystemClipboard().setContent(mapOf(DataFormat.PLAIN_TEXT to "paste-1\npaste-2")) }
        return view
    }

    @Test
    fun `the paste shortcut sends the clipboard, bracketed when the program asks for it`(robot: FxRobot) {
        val view = catWithBracketedPaste(robot, on = true)

        robot.interact {
            val shortcut = !System.getProperty("os.name").lowercase().contains("mac")
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.V, true, shortcut, false, !shortcut))
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }

        // Line breaks are sent as Enter (CR); cat -v shows the brackets' ESC as ^[.
        eventually {
            val lines = view.screenText().lines()
            assertTrue("^[[200~paste-1" in lines && "paste-2^[[201~" in lines, view.screenText())
        }
    }

    @Test
    fun `the context menu pastes the clipboard, unbracketed unless the program asks for it`(robot: FxRobot) {
        val view = catWithBracketedPaste(robot, on = false)

        robot.interact {
            view.contextMenu.items
                .single { it.text == "Paste" }
                .fire()
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }

        eventually {
            val lines = view.screenText().lines()
            assertTrue("paste-1" in lines && "paste-2" in lines, view.screenText())
        }
        assertFalse("[200~" in view.screenText(), view.screenText())
    }

    @Test
    fun `the wheel scrolls through the history of the normal screen, typing scrolls back down`(robot: FxRobot) {
        val (view, x, y) = scrollableTerminal(robot)

        robot.interact { repeat(2) { scroll(view, x, y, deltaY = 40.0) } }
        assertEquals(-6, view.scrollOrigin, "three lines per wheel step")
        robot.interact { scroll(view, x, y, deltaY = -40.0) }
        assertEquals(-3, view.scrollOrigin)

        robot.interact {
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_TYPED, "x", "", KeyCode.UNDEFINED, false, false, false, false))
        }
        assertEquals(0, view.scrollOrigin)
        robot.interact { scroll(view, x, y, deltaY = -40.0) }
        assertEquals(0, view.scrollOrigin, "not below the screen")
    }

    /** A terminal showing `seq 1 200`, so there is history to scroll through, and a point on it. */
    private fun scrollableTerminal(robot: FxRobot): Triple<TerminalView, Double, Double> {
        val view = open(robot).view
        type(robot, view, "seq 1 200")
        eventually { assertTrue("200" in view.screenText().lines(), view.screenText()) }
        return Triple(view, 2.5 * view.cell.width, 1.5 * view.cell.height)
    }

    @Test
    fun `an open terminal follows the wheel and trackpad speeds, at 50 percent two wheel steps scroll three lines`(
        robot: FxRobot,
    ) {
        val (view, x, y) = scrollableTerminal(robot)

        robot.interact { scrollSettings.apply(trackpad = 100, wheel = 50) }
        robot.interact { scroll(view, x, y, deltaY = 40.0) }
        assertEquals(-1, view.scrollOrigin)
        robot.interact { scroll(view, x, y, deltaY = 40.0) }
        assertEquals(-3, view.scrollOrigin)

        // A trackpad gesture (start, touch points, inertia, end) takes the trackpad speed; afterwards wheel steps again.
        robot.interact { scrollSettings.apply(trackpad = 200, wheel = 50) }
        robot.interact { scroll(view, x, y, deltaY = 0.0, type = ScrollEvent.SCROLL_STARTED) }
        robot.interact { scroll(view, x, y, deltaY = 2.0) }
        assertEquals(-9, view.scrollOrigin, "between the start and end of a gesture")
        robot.interact { scroll(view, x, y, deltaY = 2.0, touchCount = 2) }
        assertEquals(-15, view.scrollOrigin, "touch points")
        robot.interact { scroll(view, x, y, deltaY = 2.0, inertia = true) }
        assertEquals(-21, view.scrollOrigin, "inertia")
        robot.interact { scroll(view, x, y, deltaY = 0.0, type = ScrollEvent.SCROLL_FINISHED) }
        robot.interact { scroll(view, x, y, deltaY = 2.0) }
        assertEquals(-22, view.scrollOrigin, "a wheel step again after the gesture")
    }

    private fun mouse(
        view: TerminalView,
        type: javafx.event.EventType<MouseEvent>,
        x: Double,
        y: Double,
    ) {
        val scene = view.localToScene(x, y)
        Event.fireEvent(
            view,
            MouseEvent(
                type,
                scene.x,
                scene.y,
                scene.x,
                scene.y,
                MouseButton.PRIMARY,
                1,
                false,
                false,
                false,
                false,
                true,
                false,
                false,
                false,
                false,
                false,
                null,
            ),
        )
    }

    @Test
    fun `the mouse wheel is reported to full-screen programs that ask for it, not used for scrollback`(
        robot: FxRobot,
    ) {
        val tab = open(robot)
        val view = tab.view
        // Like Claude Code's fullscreen TUI: alternate screen, mouse reports in SGR format.
        type(robot, view, "printf '\\033[?1049h\\033[?1000h\\033[?1006h'; echo ready; cat -v")
        eventually { assertTrue("ready" in view.screenText().lines(), view.screenText()) }

        robot.interact {
            scroll(view, 2.5 * view.cell.width, 1.5 * view.cell.height, deltaY = 40.0)
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }

        eventually { assertTrue("^[[<64;3;2M" in view.screenText().lines(), view.screenText()) }
        assertEquals(0, view.scrollOrigin)
    }

    /** Fires a scroll event at the view: a wheel notch by default, a trackpad's with [inertia] or [touchCount]. */
    private fun scroll(
        view: TerminalView,
        x: Double,
        y: Double,
        deltaY: Double,
        shift: Boolean = false,
        inertia: Boolean = false,
        touchCount: Int = 0,
        type: javafx.event.EventType<ScrollEvent> = ScrollEvent.SCROLL,
    ) {
        val scene = view.localToScene(x, y)
        Event.fireEvent(
            view,
            ScrollEvent(
                type,
                scene.x,
                scene.y,
                scene.x,
                scene.y,
                shift,
                false,
                false,
                false,
                false,
                inertia,
                0.0,
                deltaY,
                0.0,
                deltaY,
                ScrollEvent.HorizontalTextScrollUnits.NONE,
                0.0,
                ScrollEvent.VerticalTextScrollUnits.NONE,
                0.0,
                touchCount,
                null,
            ),
        )
    }

    @Test
    fun `the tab warns against closing while a program runs`(robot: FxRobot) {
        val tab = open(robot)
        assertEquals(null, tab.closeWarning)

        type(robot, tab.view, "sleep 300")
        eventually { assertEquals("Terminal 1 is still running sleep.", tab.closeWarning) }

        robot.interact {
            Event.fireEvent(tab.view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.C, false, true, false, false))
        }
        eventually { assertEquals(null, tab.closeWarning) }
    }

    @Test
    fun `a tab running a command warns against closing until the command has ended, and labels its process`(
        robot: FxRobot,
    ) {
        lateinit var job: TerminalTab
        lateinit var quick: TerminalTab
        robot.interact {
            job = terminals.open(dir, "Job 1", "sleep 300") as TerminalTab
            quick = terminals.open(dir, "Job 2", "true") as TerminalTab
            root.children.setAll(job.content)
        }

        assertEquals("Job 1 is still running: sleep 300", job.closeWarning)
        val shell =
            ProcessHandle
                .of(
                    job.view.session.process
                        .pid(),
                ).orElseThrow()
        assertEquals(
            ChildProcessLabel("Job 1", dir.fileName.toString()),
            ChildProcessLabels.labelOf(shell.pid(), shell.info().startInstant().orElse(null)),
            "the Resource Monitor names the shell like its tab, with the folder's name",
        )
        assertFalse(job.closableByShortcut.value)
        eventually {
            assertTrue(quick.view.exited.get())
            assertEquals(null, quick.closeWarning)
            assertTrue(quick.closableByShortcut.value)
        }
        assertFalse(job.closableByShortcut.value)
    }

    @Test
    fun `hasEnded is exact about this Terminals open tabs whose command has ended`(robot: FxRobot) {
        val other = Terminals(fontSettings, scrollSettings, environment)
        try {
            lateinit var job: TerminalTab
            lateinit var quick: TerminalTab
            lateinit var foreign: TerminalTab
            lateinit var shell: EditorTab
            robot.interact {
                job = terminals.open(dir, "Job 1", "sleep 300") as TerminalTab
                quick = terminals.open(dir, "Job 2", "true") as TerminalTab
                foreign = other.open(dir, "Job 3", "true") as TerminalTab
                shell = terminals.open(dir)
                root.children.setAll(job.content)
            }

            eventually { assertTrue(quick.view.exited.get() && foreign.view.exited.get()) }
            robot.interact {
                assertTrue(terminals.hasEnded(quick))
                assertFalse(terminals.hasEnded(job), "still running")
                assertFalse(terminals.hasEnded(shell), "a plain shell that runs")
                assertFalse(terminals.hasEnded(foreign), "ended, but not this instance's tab")
                quick.dispose()
                assertFalse(terminals.hasEnded(quick), "closed")
            }
        } finally {
            other.close()
        }
    }

    @Test
    fun `a running terminal follows font changes and tells the shell its new size`(robot: FxRobot) {
        val tab = open(robot)
        val before = tab.view.cell

        fun shellSize(): String {
            type(robot, tab.view, "clear; echo size=\$(stty size | tr ' ' x)")
            lateinit var line: String
            eventually {
                line =
                    tab.view
                        .screenText()
                        .lines()
                        .single { it.startsWith("size=") }
            }
            return line
        }
        val sizeBefore = shellSize()

        robot.interact { fontSettings.apply(mapOf(FontArea.TERMINAL to FontSpec("Monospaced", 26.0))) }

        assertEquals(26.0, tab.view.font.size)
        assertTrue(tab.view.cell.width > before.width * 1.5, "cells grow: ${before.width} -> ${tab.view.cell.width}")
        eventually { assertTrue(shellSize() != sizeBefore, "the shell sees fewer rows and columns than $sizeBefore") }

        robot.interact { tab.dispose() }
        robot.interact { fontSettings.apply(mapOf(FontArea.TERMINAL to FontSpec("Monospaced", 10.0))) }
        assertEquals(26.0, tab.view.font.size, "closed terminals no longer follow the settings")
    }

    @Test
    fun `a command runs in a login shell in its own named tab, which shows when it ends`(robot: FxRobot) {
        lateinit var tab: TerminalTab
        robot.interact {
            tab = terminals.open(dir, "Job 1", "pwd; echo ran-\$((40 + 2))", environment) as TerminalTab
            root.children.setAll(tab.content)
        }

        eventually {
            val lines = tab.view.screenText().lines()
            assertTrue(dir.toString() in lines && "ran-42" in lines, tab.view.screenText())
            assertEquals("Job 1 (exited)", tab.title.value)
        }
        assertEquals("Terminal in $dir: pwd; echo ran-\$((40 + 2))", tab.tooltip)
    }

    @Test
    fun `a command tab asks to close after exit 0 only with closeOnSuccess, and shows a failing code`(robot: FxRobot) {
        lateinit var closing: TerminalTab
        lateinit var failing: TerminalTab
        lateinit var staying: TerminalTab
        robot.interact {
            closing = terminals.open(dir, "Closing", "exit 0", environment, closeOnSuccess = true) as TerminalTab
            failing = terminals.open(dir, "Failing", "exit 3", environment, closeOnSuccess = true) as TerminalTab
            staying = terminals.open(dir, "Staying", "exit 0", environment) as TerminalTab
        }

        eventually {
            assertTrue(closing.closeRequested.value)
            assertEquals("Failing (exited 3)", failing.title.value)
            assertEquals("Staying (exited)", staying.title.value)
        }
        assertFalse(failing.closeRequested.value)
        assertFalse(staying.closeRequested.value)
    }

    @Test
    fun `a shell that cannot be started opens no tab and uses up no number`(robot: FxRobot) {
        val failingEnvironment = System.getenv().toMutableMap()
        val failing = Terminals(fontSettings, scrollSettings, failingEnvironment)
        try {
            val shell = dir.resolve("no-shell")
            failingEnvironment["SHELL"] = shell.toString()

            robot.interact {
                val failure = assertFailsWith<TerminalStartException> { failing.open(dir) }
                assertTrue(
                    failure.message.orEmpty().startsWith("$shell could not be started in $dir ("),
                    failure.message,
                )
                assertFailsWith<TerminalStartException> { failing.open(dir, "Job 1", "true") }
                assertFailsWith<TerminalStartException> { failing.embed(dir, "true", "Run") }
            }
            assertEquals(0, failing.openCount)

            failingEnvironment["SHELL"] = "/bin/sh"
            lateinit var tab: EditorTab
            robot.interact { tab = failing.open(dir) }
            assertEquals("Terminal 1", tab.title.value)
        } finally {
            robot.interact { failing.close() }
        }
    }

    @Test
    fun `the tab shows when the shell exits, closing it ends the shell`(robot: FxRobot) {
        val first = open(robot)
        assertTrue(first.closableByShortcut.value, "a plain terminal tab closes by shortcut")
        type(robot, first.view, "exit")
        eventually { assertEquals("Terminal 1 (exited)", first.title.value) }
        assertTrue(first.closeRequested.value, "a shell that exits with 0 asks to be closed")

        val second = open(robot)
        assertEquals("Terminal 2", second.title.value)
        assertEquals(2, terminals.openCount)

        robot.interact { second.dispose() }

        assertTrue(
            second.view.session.process
                .waitFor(5, TimeUnit.SECONDS),
        )
        assertEquals(1, terminals.openCount)

        val third = open(robot)
        robot.interact { terminals.close() }

        assertEquals(0, terminals.openCount)
        assertTrue(
            third.view.session.process
                .waitFor(5, TimeUnit.SECONDS),
        )
    }
}
