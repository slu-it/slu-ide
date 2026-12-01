package dev.sluide.dockersandbox.ask

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.dockersandbox.FakeTerminalProgram
import dev.sluide.editors.area.EditorTab
import javafx.beans.property.SimpleStringProperty
import javafx.scene.Group
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.lang.ref.WeakReference
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The sessions are fakes showing the screens, titles and modes recorded from Claude Code 2.1.333
 * (`src/test/resources/claude-code`); the quiet period passes when a test says so ([quietPasses]).
 */
internal class PromptDeliveryTest {
    /** A background-task row; [cancel] is its ✕. */
    private class Row(
        val name: String,
        val cancel: () -> Unit,
    ) : AutoCloseable {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    /** An action waiting for [delay]; [elapse] runs it unless it was closed. */
    private class Timer(
        val delay: Duration,
        private val action: () -> Unit,
    ) : AutoCloseable {
        var closed = false

        override fun close() {
            closed = true
        }

        fun elapse() {
            if (closed) return
            closed = true
            action()
        }
    }

    private val rows = mutableListOf<Row>()
    private val timers = mutableListOf<Timer>()
    private val delivery =
        PromptDelivery(
            startTask = { name, cancel -> Row(name, cancel).also(rows::add) },
            later = { delay, action -> Timer(delay, action).also(timers::add) },
            quiet = QUIET,
        )

    private fun tab(name: String) =
        object : EditorTab {
            override val title = SimpleStringProperty(name)
            override val tooltip = name
            override val content = Group()
        }

    private val tab = tab("Claude Code 2")

    /** The programs of the open tabs; a closed tab has none. */
    private val programs = mutableMapOf<EditorTab, FakeTerminalProgram>()

    /** How often the delivery looked a program up: once per change it evaluates. */
    private var lookups = 0

    /** What each `onPasted` got. */
    private val pasted = mutableListOf<Boolean>()

    private fun deliver(
        program: FakeTerminalProgram?,
        prompt: String = PROMPT,
        to: EditorTab = tab,
    ) {
        if (program != null) programs[to] = program
        delivery.deliver(to, { programs[to].also { lookups++ } }, prompt) { pasted += it }
    }

    private fun <T> only(items: List<T>): T {
        assertEquals(1, items.size, "one of $items")
        return items[0]
    }

    private fun liveTimers() = timers.filterNot { it.closed }

    /** The quiet period passes with no change: every action still waiting runs. */
    private fun quietPasses() = liveTimers().forEach(Timer::elapse)

    private fun showing(screen: RecordedScreen) = FakeTerminalProgram(screen.title, screen.bracketedPaste, screen.lines)

    private fun FakeTerminalProgram.show(screen: RecordedScreen) =
        show(screen.title, screen.bracketedPaste, screen.lines)

    /** Nothing reacts any more: a change of title, mode, end or screen makes no lookup and starts no timer. */
    private fun assertLetGo(program: FakeTerminalProgram) {
        val before = lookups
        program.show(READY_TOO)
        program.ended.set(true)
        assertEquals(before, lookups, "no lookup after a change")
        assertEquals(emptyList(), program.screenActions, "no screen action left")
        assertEquals(emptyList(), liveTimers(), "no timer left")
    }

    @Test
    fun `a session READY at the call gets the prompt as it is after the quiet period, at once`() {
        val program = showing(READY)

        deliver(program)

        assertEquals(listOf(QUIET), liveTimers().map { it.delay })
        assertEquals(emptyList(), program.pastes, "not before the quiet period")
        quietPasses()
        assertEquals(listOf(PROMPT), program.pastes, "exactly the prompt, no \\r: Enter is the user's")
        assertEquals(listOf(true), pasted)
    }

    @Test
    fun `a waiting prompt shows the row Waiting for the tab until it is pasted`() {
        val program = showing(STARTING)

        deliver(program)

        val row = only(rows)
        assertEquals("Waiting for Claude Code 2", row.name)
        assertFalse(row.closed)
        program.show(READY)
        quietPasses()
        assertTrue(row.closed)
    }

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @MethodSource("waits")
    fun `a session that is not READY gets nothing until it is, and not at once`(
        file: String,
        waiting: List<String>,
        ready: String,
    ) {
        val dumps = waiting.map { recordedScreen(file, it) }
        val program = showing(dumps.first())

        deliver(program)
        for (dump in dumps) {
            program.show(dump)
            quietPasses()
        }

        assertEquals(emptyList(), program.pastes)
        program.show(recordedScreen(file, ready))
        quietPasses()
        assertEquals(listOf(PROMPT), program.pastes)
        assertEquals(listOf(false), pasted)
    }

    /**
     * The terminal reports a new screen and the program's new title separately, and nothing marks the end of one
     * update: only READY with no change at all for the quiet period counts.
     */
    @Test
    fun `a change during the quiet period starts it again`() {
        val program = showing(READY)
        deliver(program)
        val first = only(liveTimers())

        program.show(READY_TOO)
        first.elapse()

        assertEquals(emptyList(), program.pastes, "the first quiet period was cut short")
        quietPasses()
        assertEquals(listOf(PROMPT), program.pastes)
        assertEquals(listOf(true), pasted, "READY all the time")
    }

    @Test
    fun `a session turning busy during the quiet period gets nothing until idle again`() {
        val program = showing(recordedScreen("c4-paste-busy", "idle before prompt"))
        deliver(program)

        program.show(recordedScreen("c4-paste-busy", "busy before paste (title spinner)"))
        quietPasses()

        assertEquals(emptyList(), program.pastes)
        program.show(recordedScreen("c4-paste-busy", "ZEBRA shown ok=True"))
        quietPasses()
        assertEquals(listOf(PROMPT), program.pastes)
        assertEquals(listOf(false), pasted)
    }

    @Test
    fun `a screen drawn but not yet reported when the quiet period ends is read again`() {
        val program = showing(recordedScreen("c2b-askuserquestion", "idle before prompt"))
        deliver(program)

        // The terminal calls the screen actions once per pulse; this change has not been reported yet.
        program.screen = recordedScreen("c2b-askuserquestion", "dialog shown ok=True").lines
        quietPasses()

        assertEquals(emptyList(), program.pastes, "not into the dialog")
        program.show(recordedScreen("c2b-askuserquestion", "after Escape"))
        quietPasses()
        assertEquals(listOf(PROMPT), program.pastes)
        assertEquals(listOf(false), pasted)
    }

    @ParameterizedTest
    @ValueSource(strings = ["title", "bracketed paste", "screen"])
    fun `a change of the title, the mode or the screen alone is noticed`(change: String) {
        val program =
            when (change) {
                "title" -> FakeTerminalProgram(BUSY.title, true, READY.lines)
                "bracketed paste" -> FakeTerminalProgram(READY.title, false, READY.lines)
                else -> showing(DIALOG)
            }
        deliver(program)
        assertEquals(emptyList(), liveTimers())

        when (change) {
            "title" -> {
                program.windowTitle.set(READY.title)
            }

            "bracketed paste" -> {
                program.bracketedPaste.set(true)
            }

            else -> {
                program.screen = AFTER_DIALOG.lines
                program.screenActions.toList().forEach { it() }
            }
        }
        quietPasses()

        assertEquals(listOf(PROMPT), program.pastes)
    }

    @Test
    fun `a session that ends drops the prompt`() {
        val program = showing(READY)
        deliver(program)

        program.ended.set(true)

        assertEquals(listOf(true), rows.map { it.closed }, "row ended")
        assertLetGo(program)
        quietPasses()
        assertEquals(emptyList(), program.pastes)
        assertEquals(emptyList(), pasted)
    }

    @Test
    fun `a closed tab drops the prompt`() {
        val program = showing(STARTING)
        deliver(program)

        programs.remove(tab)
        // The title may still change after the tab closed, while the emulator works through what it read.
        program.show(READY)

        assertEquals(listOf(true), rows.map { it.closed }, "row ended")
        assertLetGo(program)
        assertEquals(emptyList(), program.pastes)
        assertEquals(emptyList(), pasted)
    }

    @Test
    fun `a tab closed already gets nothing`() {
        deliver(null)

        assertEquals(emptyList(), rows)
        assertEquals(emptyList(), liveTimers())
        assertEquals(emptyList(), pasted)
    }

    @Test
    fun `cancelling the row drops the prompt`() {
        val program = showing(READY)
        deliver(program)

        only(rows).cancel()

        assertEquals(listOf(true), rows.map { it.closed }, "row ended")
        assertLetGo(program)
        quietPasses()
        assertEquals(emptyList(), program.pastes)
        assertEquals(emptyList(), pasted)
    }

    @Test
    fun `a second prompt for the same tab replaces the first`() {
        val program = showing(READY)
        deliver(program, prompt = "first")

        deliver(program, prompt = PROMPT)

        assertEquals(listOf(true, false), rows.map { it.closed })
        quietPasses()
        assertEquals(listOf(PROMPT), program.pastes)
        assertEquals(listOf(true), pasted)
    }

    @Test
    fun `prompts for different tabs wait each for their own session`() {
        val other = tab("Claude Code 3")
        val programOfOther = showing(STARTING)
        val program = showing(READY)
        deliver(programOfOther, prompt = "other", to = other)

        deliver(program)
        quietPasses()
        programOfOther.show(READY)
        quietPasses()

        assertEquals(listOf(PROMPT), program.pastes)
        assertEquals(listOf("other"), programOfOther.pastes)
    }

    @Test
    fun `after the paste nothing is left subscribed`() {
        val program = showing(READY)
        deliver(program)

        quietPasses()

        assertEquals(listOf(true), rows.map { it.closed }, "row ended")
        assertLetGo(program)
        assertEquals(listOf(PROMPT), program.pastes)
    }

    /** A window's delivery lives as long as the window; it must not keep closed tabs (and their terminals). */
    @Test
    fun `after the paste the delivery lets go of the tab`() {
        val gone = pastedIntoNewTab()
        // The fakes' own lists hold the row's cancel and the timer's action, which reach the tab.
        rows.clear()
        timers.clear()

        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (gone.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(gone.get(), "the tab is still held")
    }

    private fun pastedIntoNewTab(): WeakReference<EditorTab> {
        val closing = tab("Claude Code 4")
        deliver(showing(READY), to = closing)
        quietPasses()
        programs.remove(closing)
        return WeakReference(closing)
    }

    @Test
    fun `closing drops every pending prompt and leaves nothing subscribed`() {
        val other = tab("Claude Code 3")
        val programOfOther = showing(STARTING)
        val program = showing(READY)
        deliver(programOfOther, to = other)
        deliver(program)

        delivery.close()

        assertEquals(listOf(true, true), rows.map { it.closed })
        assertLetGo(program)
        assertLetGo(programOfOther)
        quietPasses()
        assertEquals(emptyList(), program.pastes + programOfOther.pastes)
        assertEquals(emptyList(), pasted)
    }

    @Test
    fun `the production delivery waits in a cancellable task of the window`() {
        val log = mutableListOf<String>()
        val tasks = BackgroundTasks.forTests(log::add)
        val program = showing(DIALOG)

        promptDelivery(tasks).deliver(tab, { program }, PROMPT) {}

        val task = only(tasks.shown)
        assertEquals("Waiting for Claude Code 2", task.name.value)
        task.cancel()
        assertEquals(emptyList(), tasks.shown, "the task ended")
        assertEquals(emptyList(), program.screenActions, "dropped")
        assertEquals(
            listOf("started: Waiting for Claude Code 2", "cancelled", "cancelled after: Waiting for Claude Code 2"),
            // Without the task number and the duration, which differ from run to run.
            log.map { it.replace(Regex("""^task#\d+ """), "").replace(Regex(""" after [\d.]+ s:"""), " after:") },
            "logged as cancelled, not as finished",
        )
    }

    companion object {
        private val QUIET: Duration = Duration.ofMillis(250)

        // Already sanitized, as ExplainPrompt makes it; pasted as it is.
        private const val PROMPT = "Explain the following text:\n\nval answer = 42\n"

        private val STARTING = recordedScreen("c1-lifecycle", "startup 0.15s")
        private val READY = recordedScreen("c1-lifecycle", "idle title seen ok=True")
        private val READY_TOO = recordedScreen("c1-lifecycle", "idle +3s")
        private val BUSY = recordedScreen("c1-lifecycle", "busy +2s")
        private val DIALOG = recordedScreen("c2b-askuserquestion", "dialog shown ok=True")
        private val AFTER_DIALOG = recordedScreen("c2b-askuserquestion", "after Escape")

        @JvmStatic
        fun waits(): List<Arguments> =
            listOf(
                Arguments.of("c1-lifecycle", listOf("startup 0.15s"), "startup 0.45s"),
                Arguments.of("c1-lifecycle", listOf("busy +2s", "busy +6s"), "busy +10s"),
                Arguments.of("c2a-permission", listOf("dialog shown ok=True", "dialog +2s"), "after Escape"),
                Arguments.of(
                    "c2b-askuserquestion",
                    listOf("dialog shown ok=True", "dialog +2s", "after paste (no Enter)"),
                    "after Escape",
                ),
                Arguments.of("c2c-model", listOf("dialog shown ok=True", "dialog +2s"), "after Escape"),
            )
    }
}
