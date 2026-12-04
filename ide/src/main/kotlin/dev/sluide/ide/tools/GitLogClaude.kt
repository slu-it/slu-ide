package dev.sluide.ide.tools

import dev.sluide.dockersandbox.AskClaude
import dev.sluide.dockersandbox.CommitQuestion
import dev.sluide.dockersandbox.QuestionCommit
import dev.sluide.gitlog.CommitExplainRequest
import dev.sluide.gitlog.GitLogAskClaude
import java.nio.file.Path

/**
 * The git log's Ask Claude (ADR 0205) over the window's [askClaude]: its requests become questions about the
 * repository, asked for the window's project [folder]. FX thread.
 */
internal class GitLogClaude(
    private val askClaude: AskClaude,
    private val folder: () -> Path?,
) : GitLogAskClaude {
    override fun available(): Boolean = askClaude.available()

    override fun problem(request: CommitExplainRequest): String? = askClaude.problem(commitQuestion(request), folder())

    override fun explain(request: CommitExplainRequest) = askClaude.explain(commitQuestion(request), folder())
}

/** The question the git log's [request] asks; the same commits in the same order, the same file. */
internal fun commitQuestion(request: CommitExplainRequest): CommitQuestion =
    CommitQuestion(
        request.root,
        request.commits.map { QuestionCommit(it.hash, it.subject, it.merge) },
        request.path,
        request.oldPath,
    )
