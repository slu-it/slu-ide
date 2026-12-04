package dev.sluide.dockersandbox

import java.nio.file.Path

/**
 * A commit, or one file it changed, for Ask Claude to explain (ADR 0205). [repository] is the root of the work tree,
 * [hash] the full hash, [merge] whether it has more than one parent; [file] is `/`-separated and relative to
 * [repository], [oldPath] (same form) is set when it was renamed or copied. [file] null = the whole commit.
 */
data class CommitQuestion(
    val repository: Path,
    val hash: String,
    val subject: String,
    val merge: Boolean,
    val file: String? = null,
    val oldPath: String? = null,
)
