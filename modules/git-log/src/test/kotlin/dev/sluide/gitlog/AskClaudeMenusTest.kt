package dev.sluide.gitlog

import dev.sluide.git.GitChange
import dev.sluide.git.GitChangedFile
import dev.sluide.git.GitCommit
import java.nio.file.Path
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AskClaudeMenusTest {
    private val root = Path.of("/repo")

    private fun commit(
        hash: String,
        vararg parents: String,
    ) = GitCommit(hash, parents.toList(), "A", "a@example.com", Instant.EPOCH, "Subject $hash")

    @Test
    fun `a request lists the commits with their subjects and whether they are merges`() {
        val menus = AskClaudeMenus { root }
        assertEquals(
            CommitExplainRequest(
                root,
                listOf(ExplainCommit("a", "Subject a", merge = false), ExplainCommit("b", "Subject b", merge = true)),
            ),
            menus.request(listOf(commit("a", "p"), commit("b", "p", "q"))),
        )
        assertEquals(
            listOf(ExplainCommit("r", "Subject r", merge = false)),
            menus.request(listOf(commit("r")))?.commits,
        )
    }

    @Test
    fun `a request for a file carries its path and old path`() {
        val request =
            AskClaudeMenus { root }.request(
                listOf(commit("a", "p")),
                GitChangedFile(GitChange.RENAMED, "new.md", "old.md"),
            )
        assertEquals("new.md", request?.path)
        assertEquals("old.md", request?.oldPath)
    }

    @Test
    fun `there is no request without commits or without a repository`() {
        assertNull(AskClaudeMenus { root }.request(emptyList()))
        assertNull(AskClaudeMenus { null }.request(listOf(commit("a"))))
    }
}
