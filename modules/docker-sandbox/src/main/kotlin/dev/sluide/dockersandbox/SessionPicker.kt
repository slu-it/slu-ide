package dev.sluide.dockersandbox

/**
 * The question Ask Claude asks the user when sessions run: which one explains. FX-free, so tests (and the window's
 * UI tests, where a real modal dialog would hang) replace it ([AskClaude.sessionPicker]).
 */
fun interface SessionPicker {
    /**
     * Asks which session explains: one of [sessions] (tab titles), or a new one ([newSession] is its label, e.g.
     * "New Session (Claude Code)"; [newSessionProblem] says why it cannot be started, or is `null`). [preselected] is
     * the index of the session to propose. `null`: cancelled or dismissed.
     */
    fun chooseSession(
        sessions: List<String>,
        newSession: String,
        newSessionProblem: String?,
        preselected: Int,
    ): SessionChoice?
}

/** The answer of [SessionPicker.chooseSession]. */
sealed interface SessionChoice {
    /** The session at [index] of the offered ones. */
    data class Existing(
        val index: Int,
    ) : SessionChoice

    /** A new session. */
    data object NewSession : SessionChoice
}
