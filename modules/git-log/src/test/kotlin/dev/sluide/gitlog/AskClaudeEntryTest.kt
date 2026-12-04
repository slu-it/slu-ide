package dev.sluide.gitlog

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AskClaudeEntryTest {
    private val request = CommitExplainRequest(Path.of("/repo"), "abc123", "Fix it", merge = false)

    private class Fake(
        private val available: Boolean = true,
        private val problem: String? = null,
    ) : GitLogAskClaude {
        override fun available() = available

        override fun problem(request: CommitExplainRequest) = problem

        override fun explain(request: CommitExplainRequest) = Unit
    }

    @Test
    fun `an available seam gives the enabled item`() {
        assertEquals(AskClaudeEntry("Explain Commit", true), askClaudeEntry("Explain Commit", Fake(), request))
    }

    @Test
    fun `a problem is appended in brackets and disables the item`() {
        assertEquals(
            AskClaudeEntry("Explain Changes (no sandbox)", false),
            askClaudeEntry("Explain Changes", Fake(problem = "no sandbox"), request),
        )
    }

    @Test
    fun `no seam, no request or an unavailable seam give no entry`() {
        assertNull(askClaudeEntry("Explain Commit", null, request))
        assertNull(askClaudeEntry("Explain Commit", Fake(), null))
        assertNull(askClaudeEntry("Explain Commit", Fake(available = false, problem = "x"), request))
    }
}
