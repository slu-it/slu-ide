package dev.sluide.gitlog.data

import dev.sluide.git.GitCommit
import dev.sluide.git.GitRef
import dev.sluide.git.GitRefs

/**
 * A row of the git log: a commit, its part of the commit graph (ADR 0036) and the [refs] pointing at it, ordered as
 * [GitRefs.at] orders them (ADR 0037). [currentBranch] is the full refname of the checked-out branch if `HEAD` is
 * among the refs and attached to it, else `null`.
 */
internal data class GitLogRow(
    val commit: GitCommit,
    val graph: GraphRow,
    val refs: List<GitRef> = emptyList(),
    val currentBranch: String? = null,
)
