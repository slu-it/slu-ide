package dev.sluide.dockersandbox.ask

/** What a Claude Code session in a terminal is doing; Thoreau pastes a prompt (never Enter) only in [READY]. */
internal enum class ClaudeState { STARTING, READY, BUSY, DIALOG, ENDED }

private val glyphAndWord = Regex("""^\S \S""")
private val ruleLine = Regex("""^─{20,}$""")
private val promptLine = Regex("""^❯""")
private val dialogHint = Regex("""(Enter|Esc) to (select|cancel|confirm|save)|Tab to amend""")

/**
 * Tells from what a terminal shows what the Claude Code session in it is doing. Measured against Claude Code
 * 2.1.333 (120x40 recordings in `src/test/resources/claude-code`):
 *
 * - [ended] (the process is gone) wins over everything.
 * - [STARTING]: no bracketed paste mode (`?2004h`) yet, or a title without a glyph (`""` and `"Claude Code"` at
 *   startup, and again after `/exit`). After the first prompt the title is `✳ <topic>`, not `✳ Claude Code`.
 * - [BUSY]: the title glyph is a spinner (`◐`, `◑`) while Claude works; the idle glyph is `✳`.
 * - [READY] or [DIALOG]: permission, question and `/model` dialogs keep the `✳` title and bracketed paste, so only
 *   the [screen] tells whether the input box is showing (see [atInputBox]).
 *
 * The screen part is a heuristic over Claude Code's layout (2.1.333), and fail-safe: anything unrecognised is
 * [DIALOG] (Thoreau waits), never [READY].
 */
internal fun claudeState(
    title: String,
    bracketedPaste: Boolean,
    ended: Boolean,
    screen: List<String>,
): ClaudeState =
    when {
        ended -> ClaudeState.ENDED
        !bracketedPaste || !glyphAndWord.containsMatchIn(title) -> ClaudeState.STARTING
        !title.startsWith("✳") -> ClaudeState.BUSY
        atInputBox(screen) -> ClaudeState.READY
        else -> ClaudeState.DIALOG
    }

/**
 * The input box is two rules of 20 or more `─` with the `❯` prompt line right under the upper one and one or two
 * footer lines after the lower one (ignoring blank lines at the end), the footer showing no dialog hint
 * ("Enter to select", "Esc to cancel", "Tab to amend"). Dashed `╌` or `▔` rules (diffs, dialogs) do not count.
 */
private fun atInputBox(screen: List<String>): Boolean {
    val lines = screen.map { it.trimEnd() }.dropLastWhile { it.isEmpty() }
    val rules = lines.indices.filter { ruleLine.matches(lines[it]) }
    if (rules.size < 2) return false
    val upper = rules[rules.size - 2]
    val lower = rules.last()
    val footerLines = lines.lastIndex - lower
    return footerLines in 1..2 &&
        promptLine.containsMatchIn(lines[upper + 1]) &&
        lines.drop(lower + 1).none { dialogHint.containsMatchIn(it) }
}
