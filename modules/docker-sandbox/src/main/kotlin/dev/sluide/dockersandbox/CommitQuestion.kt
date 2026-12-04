package dev.sluide.dockersandbox

import java.nio.file.Path

/** One commit of a [CommitQuestion]: full [hash], its [subject], [merge] = more than one parent. */
data class QuestionCommit(
    val hash: String,
    val subject: String,
    val merge: Boolean,
)

/**
 * One or more commits, or one file a single commit changed, for Ask Claude to explain (ADR 0205). [repository] is the
 * root of the work tree; [commits] in the git log's table order (newest first), not empty; [file] (`/`-separated,
 * relative to [repository]) and [oldPath] (renamed or copied) only with exactly one commit.
 */
data class CommitQuestion(
    val repository: Path,
    val commits: List<QuestionCommit>,
    val file: String? = null,
    val oldPath: String? = null,
) {
    init {
        require(commits.isNotEmpty()) { "no commits" }
        require(file == null || commits.size == 1) { "a file needs exactly one commit" }
        require(oldPath == null || file != null) { "an old path needs a file" }
    }
}
