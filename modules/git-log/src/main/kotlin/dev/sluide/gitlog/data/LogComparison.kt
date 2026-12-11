package dev.sluide.gitlog.data

import dev.sluide.git.GitLogFilter
import dev.sluide.git.GitRef
import dev.sluide.git.GitRefs

/** Which commits a comparison of a ref with `HEAD` lists (ADR 0044). */
internal enum class ComparisonSide {
    /** Those of the ref that are not in `HEAD`. */
    REF_ONLY,

    /** Those of `HEAD` that are not in the ref. */
    HEAD_ONLY,
}

/** The git log compares [ref] (a branch, remote branch or tag) with `HEAD`, listing the commits of [side] (ADR 0044). */
internal data class LogComparison(
    val ref: GitRef,
    val side: ComparisonSide = ComparisonSide.REF_ONLY,
) {
    /** [filter] limited to the commits of [side]: the range `<ref> ^HEAD` or `HEAD ^<ref>`, instead of its revisions. */
    fun limit(filter: GitLogFilter): GitLogFilter =
        when (side) {
            ComparisonSide.REF_ONLY -> filter.copy(revisions = listOf(ref.name), excluded = listOf(HEAD))
            ComparisonSide.HEAD_ONLY -> filter.copy(revisions = listOf(HEAD), excluded = listOf(ref.name))
        }

    /** Why the refs [refs] end this comparison: its ref is gone or checked out; `null` if they do not. */
    fun endedBy(refs: GitRefs): ComparisonEnd? =
        when {
            refs.refs.none { it.name == ref.name } -> ComparisonEnd.GONE
            refs.currentBranch == ref.name -> ComparisonEnd.CURRENT
            else -> null
        }

    private companion object {
        const val HEAD = "HEAD"
    }
}

/** Why a comparison ended by itself, after a refresh (ADR 0044). */
internal enum class ComparisonEnd {
    /** The compared ref no longer exists. */
    GONE,

    /** The compared ref is the checked-out branch now. */
    CURRENT,
}
