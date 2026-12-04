package dev.sluide.dockersandbox

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.dockersandbox.ask.AskClaudeExtension
import dev.sluide.dockersandbox.ask.DockerSandboxSessions
import dev.sluide.dockersandbox.ask.ExplainPrompt
import dev.sluide.dockersandbox.ask.FxAskClaudeDialogs
import dev.sluide.dockersandbox.ask.MAX_PROMPT_TEXT
import dev.sluide.dockersandbox.ask.PromptDelivery
import dev.sluide.dockersandbox.ask.SandboxSessions
import dev.sluide.dockersandbox.ask.promptDelivery
import dev.sluide.dockersandbox.ask.repositoryInProject
import dev.sluide.editors.area.EditorTab
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.terminal.TerminalProgram
import dev.sluide.terminal.TerminalStartException
import dev.sluide.terminal.Terminals
import javafx.stage.Window
import java.lang.ref.WeakReference
import java.nio.file.Path

/**
 * "Ask Claude" of the code editors' context menu: sends a prompt to a Claude Code session of this window's Docker
 * sandbox tabs ([editorExtension]). Thoreau pastes the prompt and never presses Enter. FX thread.
 */
class AskClaude internal constructor(
    private val sessions: SandboxSessions,
    private val program: (EditorTab) -> TerminalProgram?,
    private val delivery: PromptDelivery,
    private val openTab: (EditorTab) -> Unit,
    private val selectTab: (EditorTab) -> Unit,
    private val showError: (String) -> Unit,
    /** Asks which session explains when some run; the window's tests replace it, as a real dialog would block. */
    var sessionPicker: SessionPicker,
) : AutoCloseable {
    /** For the window: [openTab] and [selectTab] show tabs, [showError] an error message, [dialogOwner] owns the chooser. */
    constructor(
        dockerSandbox: DockerSandbox,
        terminals: Terminals,
        tasks: BackgroundTasks,
        openTab: (EditorTab) -> Unit,
        selectTab: (EditorTab) -> Unit,
        showError: (String) -> Unit,
        dialogOwner: () -> Window?,
    ) : this(
        DockerSandboxSessions(dockerSandbox),
        terminals::program,
        promptDelivery(tasks),
        openTab,
        selectTab,
        showError,
        FxAskClaudeDialogs(dialogOwner),
    )

    /** Adds Ask Claude to the context menu of code editors. */
    val editorExtension: CodeEditorExtension = AskClaudeExtension(this)

    /** The session tab Ask Claude used last (chosen or started), for the chooser's preselection. */
    private var lastUsed = WeakReference<EditorTab>(null)

    /** Whether `sbx` was found. */
    fun available(): Boolean = sessions.consoleProblem() == null

    /** Why no session can be asked in [folder], `null` if one runs or a new one may start. */
    internal fun problem(folder: Path?): String? =
        if (sessions.running.isNotEmpty()) null else sessions.problem(SandboxAction.forFolder(folder), folder)

    /**
     * Why [question] cannot be asked in [folder] now, `null` if it can: no session possible, the repository's git data
     * outside [folder] (the sandbox mounts only that), or a prompt over the size limit. Reads the file system.
     */
    fun problem(
        question: CommitQuestion,
        folder: Path?,
    ): String? = commitPrompt(question, folder).first

    /** Asks Claude to explain [question] like the editor's items do; does nothing when [problem] is set. */
    fun explain(
        question: CommitQuestion,
        folder: Path?,
    ) {
        val (problem, prompt) = commitPrompt(question, folder)
        if (problem == null) ask(prompt, folder)
    }

    /** The [problem] of [question] and the prompt it asks (empty when no prompt could be built). */
    private fun commitPrompt(
        question: CommitQuestion,
        folder: Path?,
    ): Pair<String?, String> {
        problem(folder)?.let { return it to "" }
        val repositoryPath =
            repositoryInProject(question.repository, folder) ?: return "repository outside the project folder" to ""
        val prompt = ExplainPrompt.ofCommit(question, repositoryPath)
        return (if (prompt.length > MAX_PROMPT_TEXT) "larger than 100 KiB" else null) to prompt
    }

    /**
     * Sends [prompt] to a session the user chooses when some run, else to a new one started for [folder]. The tab is
     * selected and its terminal focused at once, never later (the user's click just happened); the paste may wait.
     */
    internal fun ask(
        prompt: String,
        folder: Path?,
    ) {
        val action = SandboxAction.forFolder(folder)
        val running = sessions.running
        val tab =
            if (running.isEmpty()) {
                start(action, folder)
            } else {
                val preselected = running.indexOf(lastUsed.get()).takeIf { it >= 0 } ?: running.lastIndex
                val choice =
                    sessionPicker.chooseSession(
                        running.map { it.title.value },
                        "New Session (${action.title})",
                        sessions.problem(action, folder),
                        preselected,
                    )
                when (choice) {
                    null -> null
                    is SessionChoice.Existing -> running[choice.index].takeIf { it in sessions.running }
                    SessionChoice.NewSession -> start(action, folder)
                }
            } ?: return
        lastUsed = WeakReference(tab)
        selectTab(tab)
        tab.content.requestFocus()
        // Nothing selects or focuses after this, whenever the paste happens: a late change would send the user's typing
        // to the terminal (ADR 0204).
        delivery.deliver(tab, { program(tab) }, prompt)
    }

    /** Starts a session like the Docker Sandbox menu and opens its tab; tells the user why it cannot. */
    private fun start(
        action: SandboxAction,
        folder: Path?,
    ): EditorTab? =
        try {
            sessions.open(action, folder).also(openTab)
        } catch (e: SandboxNotAllowedException) {
            showError("${action.title} cannot be started. ${e.message}")
            null
        } catch (e: TerminalStartException) {
            showError("${action.title} cannot be started. ${e.message}")
            null
        }

    /** Drops the prompts still waiting. */
    override fun close() = delivery.close()
}
