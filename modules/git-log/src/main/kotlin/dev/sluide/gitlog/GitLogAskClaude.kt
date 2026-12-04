package dev.sluide.gitlog

import java.nio.file.Path

/** One commit of a [CommitExplainRequest]: full [hash], its [subject], [merge] = more than one parent. */
data class ExplainCommit(
    val hash: String,
    val subject: String,
    val merge: Boolean,
)

/**
 * Commits of the git log, or one file a single commit changed, to explain (ADR 0205): [root] is the repository's work
 * tree, [commits] the selected ones in table order (top row first), not empty; [path] (`/`-separated, relative to
 * [root]) and [oldPath] (renamed or copied) only with exactly one commit.
 */
data class CommitExplainRequest(
    val root: Path,
    val commits: List<ExplainCommit>,
    val path: String? = null,
    val oldPath: String? = null,
) {
    init {
        require(commits.isNotEmpty())
        require(path == null || commits.size == 1)
        require(oldPath == null || path != null)
    }
}

/** Ask Claude in the git log's menus (ADR 0205); `ide` connects it to the window's Docker sandbox sessions. FX thread. */
interface GitLogAskClaude {
    /** Whether the menus show Ask Claude at all; asked each time a menu opens. */
    fun available(): Boolean

    /** Why [request] cannot be asked now (shown after the item's text), null if it can; asked when a menu opens. */
    fun problem(request: CommitExplainRequest): String?

    fun explain(request: CommitExplainRequest)
}

/** The item of an Ask Claude submenu: its [text] (with the problem in brackets, if any) and whether it is [enabled]. */
internal data class AskClaudeEntry(
    val text: String,
    val enabled: Boolean,
)

/**
 * The item [action] ("Explain Commit") of the Ask Claude submenu for [request]; `null` (no submenu) without [askClaude],
 * without a [request] (not exactly one commit or file selected) or while it is not [GitLogAskClaude.available]. A
 * [GitLogAskClaude.problem] is appended in brackets and greys the item out.
 */
internal fun askClaudeEntry(
    action: String,
    askClaude: GitLogAskClaude?,
    request: CommitExplainRequest?,
): AskClaudeEntry? {
    if (askClaude == null || request == null || !askClaude.available()) return null
    val problem = askClaude.problem(request)
    return AskClaudeEntry(if (problem == null) action else "$action ($problem)", problem == null)
}

/** The text of the commit menu's Ask Claude item for [count] selected commits. */
internal fun explainCommitsText(count: Int): String = if (count > 1) "Explain Commits" else "Explain Commit"
