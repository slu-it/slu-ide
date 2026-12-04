package dev.sluide.ide.tools

import dev.sluide.dockersandbox.CommitQuestion
import dev.sluide.dockersandbox.QuestionCommit
import dev.sluide.gitlog.CommitExplainRequest
import dev.sluide.gitlog.ExplainCommit
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

internal class GitLogClaudeTest {
    private val root = Path.of("/repo")

    @Test
    fun `several commits keep their order, subjects and merge flags`() {
        val request =
            CommitExplainRequest(root, listOf(ExplainCommit("b2", "Second", true), ExplainCommit("a1", "First", false)))

        assertEquals(
            CommitQuestion(root, listOf(QuestionCommit("b2", "Second", true), QuestionCommit("a1", "First", false))),
            commitQuestion(request),
        )
    }

    @Test
    fun `a file of one commit keeps its path and old path`() {
        val request =
            CommitExplainRequest(root, listOf(ExplainCommit("a1", "First", false)), "src/New.kt", "src/Old.kt")

        assertEquals(
            CommitQuestion(root, listOf(QuestionCommit("a1", "First", false)), "src/New.kt", "src/Old.kt"),
            commitQuestion(request),
        )
    }
}
