package dev.sluide.gitlog

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AskClaudeEntryTest {
    private val request =
        CommitExplainRequest(Path.of("/repo"), listOf(ExplainCommit("abc123", "Fix it", merge = false)))

    @Test
    fun `an available seam gives the enabled item`() {
        assertEquals(AskClaudeEntry("Explain Commit", true), askClaudeEntry("Explain Commit", FakeAskClaude(), request))
    }

    @Test
    fun `a problem is appended in brackets and disables the item`() {
        assertEquals(
            AskClaudeEntry("Explain Changes (no sandbox)", false),
            askClaudeEntry("Explain Changes", FakeAskClaude(problem = "no sandbox"), request),
        )
    }

    @Test
    fun `no seam, no request or an unavailable seam give no entry`() {
        assertNull(askClaudeEntry("Explain Commit", null, request))
        assertNull(askClaudeEntry("Explain Commit", FakeAskClaude(), null))
        assertNull(askClaudeEntry("Explain Commit", FakeAskClaude(available = false, problem = "x"), request))
    }

    @Test
    fun `the item names one commit or several`() {
        assertEquals("Explain Commit", explainCommitsText(1))
        assertEquals("Explain Commits", explainCommitsText(2))
        assertEquals("Explain Commits", explainCommitsText(5))
    }

    @Test
    fun `a request needs commits, and a file only one`() {
        val commit = ExplainCommit("a", "s", merge = false)
        assertFailsWith<IllegalArgumentException> { CommitExplainRequest(Path.of("/r"), emptyList()) }
        assertFailsWith<IllegalArgumentException> {
            CommitExplainRequest(Path.of("/r"), listOf(commit, commit), path = "f")
        }
        assertEquals("f", CommitExplainRequest(Path.of("/r"), listOf(commit), path = "f").path)
        // The sandbox's question requires the same (CommitQuestion), so the menu never meets it unchecked.
        assertFailsWith<IllegalArgumentException> { CommitExplainRequest(Path.of("/r"), listOf(commit), oldPath = "o") }
    }
}
