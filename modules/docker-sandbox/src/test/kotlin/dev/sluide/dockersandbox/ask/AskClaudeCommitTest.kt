package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.CommitQuestion
import dev.sluide.dockersandbox.QuestionCommit
import dev.sluide.dockersandbox.SandboxAction
import dev.sluide.dockersandbox.SessionChoice
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Ask Claude about commits over fakes: what is pasted, and when it cannot be asked. */
internal class AskClaudeCommitTest {
    @TempDir
    lateinit var root: Path

    private val f = AskClaudeFixture()
    private val project get() = root.resolve("proj").createDirectories()

    private fun repo(path: Path): Path = path.createDirectories().also { it.resolve(".git").createDirectories() }

    private fun question(
        repository: Path,
        subject: String = "Fix it",
    ) = CommitQuestion(repository, listOf(QuestionCommit("abc", subject, false)))

    @Test
    fun `explain pastes the commit prompt with the repository's path into a new session`() {
        f.sessions.started = { f.ready() }

        f.askClaude.explain(question(repo(project.resolve("libs/x"))), project)
        f.quietPasses()

        val program = f.sessions.programs.getValue(f.opened.single())
        assertEquals(
            listOf("Explain commit abc (\"Fix it\") of the repository in libs/x: what it changes and why."),
            program.pastes,
        )
        assertEquals(listOf<Pair<SandboxAction, Path?>>(SandboxAction.CLAUDE_CODE to project), f.sessions.opened)
    }

    @Test
    fun `explain asks which running session gets the prompt`() {
        val tab = f.sessions.addSession(f.ready())
        f.dialogs.answer = SessionChoice.Existing(0)

        f.askClaude.explain(question(repo(project)), project)
        f.quietPasses()

        assertEquals(1, f.dialogs.asked.size)
        assertEquals(
            listOf("Explain commit abc (\"Fix it\"): what it changes and why."),
            f.sessions.programs
                .getValue(tab)
                .pastes,
        )
    }

    @Test
    fun `explain does nothing when the repository is outside the project folder`() {
        val tab = f.sessions.addSession(f.ready())
        f.dialogs.answer = SessionChoice.Existing(0)

        f.askClaude.explain(question(repo(root.resolve("other"))), project)
        f.quietPasses()

        assertEquals(emptyList(), f.dialogs.asked)
        assertEquals(emptyList(), f.sessions.opened)
        assertEquals(emptyList(), f.selected)
        assertEquals(emptyList(), f.errors)
        assertEquals(
            emptyList(),
            f.sessions.programs
                .getValue(tab)
                .pastes,
        )
    }

    @Test
    fun `explain does nothing for a prompt over the size limit`() {
        f.sessions.addSession(f.ready())

        f.askClaude.explain(question(repo(project), "a".repeat(limitSubject() + 1)), project)

        assertEquals(emptyList(), f.dialogs.asked)
        assertEquals(emptyList(), f.opened)
    }

    @Test
    fun `explain does nothing when no session is possible`() {
        f.sessions.problem = "No folder is open."

        f.askClaude.explain(question(repo(project)), project)

        assertEquals(emptyList(), f.sessions.opened)
        assertEquals(emptyList(), f.errors)
    }

    @Test
    fun `a repository inside the project folder can be asked`() {
        assertNull(f.askClaude.problem(question(repo(project.resolve("a"))), project))
    }

    @Test
    fun `a repository outside the project folder is a problem`() {
        assertEquals(
            "repository outside the project folder",
            f.askClaude.problem(question(repo(root.resolve("other"))), project),
        )
    }

    @Test
    fun `without a project folder the repository is outside`() {
        assertEquals("repository outside the project folder", f.askClaude.problem(question(repo(project)), null))
    }

    @Test
    fun `the folder's problem comes before the repository's`() {
        f.sessions.problem = "No folder is open."

        assertEquals("No folder is open.", f.askClaude.problem(question(repo(root.resolve("other"))), project))
    }

    @Test
    fun `a prompt exactly at the limit can be asked and one char more is a problem`() {
        val subject = limitSubject()
        val repository = repo(project)

        assertNull(f.askClaude.problem(question(repository, "a".repeat(subject)), project))
        assertEquals(
            "larger than 100 KiB",
            f.askClaude.problem(question(repository, "a".repeat(subject + 1)), project),
        )
    }

    @Test
    fun `the repository's problem comes before the size`() {
        val big = question(repo(root.resolve("other")), "a".repeat(limitSubject() + 1))

        assertEquals("repository outside the project folder", f.askClaude.problem(big, project))
    }

    /** The subject length that makes the prompt of a one-commit question exactly [MAX_PROMPT_TEXT] long. */
    private fun limitSubject(): Int = MAX_PROMPT_TEXT - ExplainPrompt.ofCommit(question(root, ""), "").length - 5
}
