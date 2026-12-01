package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.AskClaude
import dev.sluide.dockersandbox.FakeTerminalProgram
import dev.sluide.dockersandbox.SandboxAction
import dev.sluide.dockersandbox.SessionChoice
import dev.sluide.dockersandbox.SessionPicker
import dev.sluide.editors.area.EditorTab
import javafx.beans.property.SimpleStringProperty
import javafx.scene.layout.Region
import java.nio.file.Path
import java.time.Duration

/** A tab whose content counts the focus requests. */
internal class FakeSessionTab(
    name: String,
) : EditorTab {
    override val title = SimpleStringProperty(name)
    override val tooltip = name
    override val content = FocusRegion()
    val focusRequests get() = content.focusRequests
}

/** A region that counts its focus requests. */
internal class FocusRegion : Region() {
    var focusRequests = 0

    override fun requestFocus() {
        focusRequests++
    }
}

/** The window's sessions as a fake: running tabs with programs, what `open` does, what the user is told. */
internal class FakeSandboxSessions : SandboxSessions {
    val programs = mutableMapOf<EditorTab, FakeTerminalProgram>()
    private val tabs = mutableListOf<FakeSessionTab>()
    override val running: List<EditorTab> get() = tabs.filterNot { programs.getValue(it).ended.value }

    /** Set until `sbx` is found. */
    var consoleProblem: String? = null

    /** What [problem] answers, whatever the action. */
    var problem: String? = null

    /** Thrown by [open] when set. */
    var openFails: RuntimeException? = null

    /** The (action, folder) of every [open]. */
    val opened = mutableListOf<Pair<SandboxAction, Path?>>()

    /** Shows what a new session shows right after it started. */
    var started: () -> FakeTerminalProgram = { FakeTerminalProgram() }

    override fun problem(
        action: SandboxAction,
        folder: Path?,
    ) = problem

    override fun consoleProblem() = consoleProblem

    override fun open(
        action: SandboxAction,
        folder: Path?,
    ): EditorTab {
        opened += action to folder
        openFails?.let { throw it }
        return addSession(started(), "Claude Code ${tabs.size + 1}")
    }

    /** Adds a running session tab showing [program]. */
    fun addSession(
        program: FakeTerminalProgram,
        name: String = "Claude Code ${tabs.size + 1}",
    ): FakeSessionTab =
        FakeSessionTab(name).also {
            tabs += it
            programs[it] = program
        }
}

/** Answers [SessionPicker.chooseSession] with [answer] and records what it was asked. */
internal class FakeAskClaudeDialogs : SessionPicker {
    var answer: SessionChoice? = null

    /** Runs while the dialog is open, before it answers (the user takes time). */
    var beforeAnswer: () -> Unit = {}
    val asked = mutableListOf<Asked>()

    data class Asked(
        val sessions: List<String>,
        val newSession: String,
        val newSessionProblem: String?,
        val preselected: Int,
    )

    override fun chooseSession(
        sessions: List<String>,
        newSession: String,
        newSessionProblem: String?,
        preselected: Int,
    ): SessionChoice? {
        asked += Asked(sessions, newSession, newSessionProblem, preselected)
        beforeAnswer()
        return answer
    }
}

/** An [AskClaude] over fakes; [quietPasses] lets the delivery's quiet period pass. */
internal class AskClaudeFixture {
    val sessions = FakeSandboxSessions()
    val dialogs = FakeAskClaudeDialogs()
    val opened = mutableListOf<EditorTab>()
    val selected = mutableListOf<EditorTab>()
    val errors = mutableListOf<String>()

    private class Timer(
        val action: () -> Unit,
    ) : AutoCloseable {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    private val timers = mutableListOf<Timer>()

    val askClaude =
        AskClaude(
            sessions,
            { sessions.programs[it] },
            PromptDelivery(
                startTask = { _, _ -> AutoCloseable {} },
                later = { _: Duration, action -> Timer(action).also(timers::add) },
            ),
            opened::add,
            selected::add,
            errors::add,
            dialogs,
        )

    /** The quiet period passes with no change: every action still waiting runs. */
    fun quietPasses() =
        timers.toList().forEach {
            if (!it.closed) {
                it.closed = true
                it.action()
            }
        }

    /** The screen of an idle Claude Code at its input box. */
    fun ready() =
        recordedScreen("c1-lifecycle", "idle title seen ok=True").let {
            FakeTerminalProgram(it.title, it.bracketedPaste, it.lines)
        }
}
