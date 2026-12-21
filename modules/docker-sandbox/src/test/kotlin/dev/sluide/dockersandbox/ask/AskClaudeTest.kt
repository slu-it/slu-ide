package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.FakeTerminalProgram
import dev.sluide.dockersandbox.SandboxAction
import dev.sluide.dockersandbox.SandboxNotAllowedException
import dev.sluide.dockersandbox.SessionChoice
import dev.sluide.editors.area.EditorTab
import dev.sluide.terminal.TerminalStartException
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The flow of Ask Claude over fakes: which session gets the prompt, what the user is asked and told. */
internal class AskClaudeTest {
    @TempDir
    lateinit var folder: Path

    private val f = AskClaudeFixture()

    @Test
    fun `a new session is opened, selected and focused at once, gets the prompt once it is ready and no focus later`() {
        f.sessions.started = { FakeTerminalProgram() }

        f.askClaude.ask("PROMPT", folder)

        val tab = f.opened.single() as FakeSessionTab
        assertEquals(listOf<EditorTab>(tab), f.selected, "selected at once")
        assertEquals(1, tab.focusRequests, "focused at the click, before any paste")
        assertEquals(emptyList(), f.dialogs.asked, "nothing to choose from")
        val program = f.sessions.programs.getValue(tab)
        assertEquals(emptyList(), program.pastes, "still starting")
        val ready = f.ready()
        program.show(ready.windowTitle.value, true, ready.screenLines())
        f.quietPasses()
        assertEquals(listOf("PROMPT"), program.pastes)
        assertEquals(1, tab.focusRequests, "nothing is focused after the wait")
        assertEquals(1, f.selected.size, "nor selected again")
    }

    @Test
    fun `the new session starts with the action of the folder`() {
        f.sessions.started = { f.ready() }
        f.askClaude.ask("P", folder)
        folder.resolve("sbxenv.yaml").createFile()
        f.sessions.running.forEach {
            f.sessions.programs
                .getValue(it)
                .ended
                .set(true)
        }
        f.askClaude.ask("P", folder)

        assertEquals(
            listOf<Pair<SandboxAction, Path?>>(
                SandboxAction.CLAUDE_CODE to folder,
                SandboxAction.ENVIRONMENT to folder,
            ),
            f.sessions.opened,
        )
    }

    @Test
    fun `a start that fails shows the error with the action's title and delivers nothing`() {
        for (failure in listOf(
            SandboxNotAllowedException("No folder is open."),
            TerminalStartException("no shell", RuntimeException("x")),
        )) {
            f.sessions.openFails = failure

            f.askClaude.ask("P", folder)

            assertEquals("Claude Code cannot be started. ${failure.message}", f.errors.last())
        }
        assertEquals(2, f.errors.size)
        assertEquals(emptyList(), f.opened)
        assertEquals(emptyList(), f.selected)
    }

    @Test
    fun `with running sessions the chooser gets their titles in order, the new session and the newest preselected`() {
        f.sessions.addSession(f.ready(), "Docker Sandbox 1")
        f.sessions.addSession(f.ready(), "Docker Sandbox 3")
        f.sessions.problem = "No folder is open."

        f.askClaude.ask("P", folder)

        assertEquals(
            listOf(
                FakeAskClaudeDialogs.Asked(
                    listOf("Docker Sandbox 1", "Docker Sandbox 3"),
                    "New Session (Claude Code)",
                    "No folder is open.",
                    1,
                ),
            ),
            f.dialogs.asked,
        )
        assertEquals(emptyList(), f.sessions.opened, "cancelled: nothing started")
    }

    @Test
    fun `the new session is labelled by the action of the folder`() {
        f.sessions.addSession(f.ready())
        folder.resolve("sbxenv.yaml").createFile()

        f.askClaude.ask("P", folder)

        assertEquals(
            "New Session (Environment)",
            f.dialogs.asked
                .single()
                .newSession,
        )
        assertNull(
            f.dialogs.asked
                .single()
                .newSessionProblem,
        )
    }

    @Test
    fun `cancelling the chooser does nothing`() {
        val tab = f.sessions.addSession(f.ready())
        f.dialogs.answer = null

        f.askClaude.ask("P", folder)
        f.quietPasses()

        assertEquals(emptyList(), f.selected)
        assertEquals(emptyList(), f.opened)
        assertEquals(
            emptyList(),
            f.sessions.programs
                .getValue(tab)
                .pastes,
        )
    }

    @Test
    fun `an existing session is selected and focused at once and gets the prompt once it sits at its input box`() {
        val first = f.sessions.addSession(f.ready())
        val second = f.sessions.addSession(f.ready())
        f.dialogs.answer = SessionChoice.Existing(0)

        f.askClaude.ask("P", folder)

        assertEquals(listOf<EditorTab>(first), f.selected)
        assertEquals(emptyList(), f.opened, "an existing tab is already open")
        assertEquals(1, first.focusRequests, "focused at the click, before the paste")
        f.quietPasses()
        assertEquals(
            listOf("P"),
            f.sessions.programs
                .getValue(first)
                .pastes,
        )
        assertEquals(
            emptyList(),
            f.sessions.programs
                .getValue(second)
                .pastes,
        )
        assertEquals(1, first.focusRequests)
        assertEquals(0, second.focusRequests)
    }

    @Test
    fun `the session of the chosen index gets the prompt, not the first`() {
        f.sessions.addSession(f.ready())
        val second = f.sessions.addSession(f.ready())
        f.dialogs.answer = SessionChoice.Existing(1)

        f.askClaude.ask("P", folder)
        f.quietPasses()

        assertEquals(listOf<EditorTab>(second), f.selected)
        assertEquals(
            listOf("P"),
            f.sessions.programs
                .getValue(second)
                .pastes,
        )
    }

    @Test
    fun `a busy existing session is selected and focused at once, gets the paste only once ready and nothing more`() {
        val busy = recordedScreen("c1-lifecycle", "busy +2s")
        val program = FakeTerminalProgram(busy.title, busy.bracketedPaste, busy.lines)
        val tab = f.sessions.addSession(program)
        f.dialogs.answer = SessionChoice.Existing(0)

        f.askClaude.ask("P", folder)
        f.quietPasses()

        assertEquals(listOf<EditorTab>(tab), f.selected)
        assertEquals(1, tab.focusRequests, "focused at the click")
        assertEquals(emptyList(), program.pastes)
        val ready = f.ready()
        program.show(ready.windowTitle.value, true, ready.screenLines())
        f.quietPasses()
        assertEquals(listOf("P"), program.pastes)
        assertEquals(1, tab.focusRequests, "no late focus")
        assertEquals(1, f.selected.size, "no late selection")
    }

    @Test
    fun `a session that ends while the chooser is open gets nothing and no error follows`() {
        val first = f.sessions.addSession(f.ready())
        f.sessions.addSession(f.ready())
        f.dialogs.answer = SessionChoice.Existing(0)
        f.dialogs.beforeAnswer = {
            f.sessions.programs
                .getValue(first)
                .ended
                .set(true)
        }

        f.askClaude.ask("P", folder)
        f.quietPasses()

        assertEquals(emptyList(), f.selected)
        assertEquals(0, first.focusRequests)
        assertEquals(
            emptyList(),
            f.sessions.programs
                .getValue(first)
                .pastes,
        )
        assertEquals(emptyList(), f.errors)
    }

    @Test
    fun `the new session of the chooser starts and gets the prompt`() {
        f.sessions.addSession(f.ready())
        f.sessions.started = { f.ready() }
        f.dialogs.answer = SessionChoice.NewSession

        f.askClaude.ask("P", folder)
        f.quietPasses()

        val started = f.opened.single()
        assertEquals(listOf(started), f.selected)
        assertEquals(
            listOf("P"),
            f.sessions.programs
                .getValue(started)
                .pastes,
        )
        assertEquals(1, (started as FakeSessionTab).focusRequests)
    }

    @Test
    fun `the chooser proposes the session used last while it runs, else the newest`() {
        f.sessions.addSession(f.ready())
        f.sessions.addSession(f.ready())
        f.sessions.addSession(f.ready())
        f.dialogs.answer = SessionChoice.Existing(0)
        f.askClaude.ask("P", folder)
        f.askClaude.ask("P", folder)
        assertEquals(listOf(2, 0), f.dialogs.asked.map { it.preselected })

        // The last used one ends: the newest is proposed again.
        f.sessions.programs
            .getValue(f.sessions.running[0])
            .ended
            .set(true)
        f.askClaude.ask("P", folder)
        assertEquals(
            1,
            f.dialogs.asked
                .last()
                .preselected,
        )
    }

    @Test
    fun `a session started by Ask Claude is the one proposed next`() {
        f.sessions.addSession(f.ready())
        f.sessions.started = { f.ready() }
        f.dialogs.answer = SessionChoice.NewSession
        f.askClaude.ask("P", folder)
        f.sessions.addSession(f.ready(), "Docker Sandbox 9")
        f.dialogs.answer = null

        f.askClaude.ask("P", folder)

        assertEquals(
            1,
            f.dialogs.asked
                .last()
                .preselected,
            "the started one (index 1), not the newest (2)",
        )
    }

    @Test
    fun `closing drops a prompt that still waits`() {
        f.sessions.started = { FakeTerminalProgram() }
        f.askClaude.ask("P", folder)
        val program = f.sessions.programs.getValue(f.opened.single())
        val ready = f.ready()

        f.askClaude.close()
        program.show(ready.windowTitle.value, true, ready.screenLines())
        f.quietPasses()

        assertEquals(emptyList(), program.pastes)
        assertSame(f.opened.single(), f.selected.single())
        assertTrue(program.screenActions.isEmpty())
    }
}
