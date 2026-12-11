package dev.sluide.gitlog.data

/** What the commit list shows when it has no rows, or a failure above kept rows. */
internal enum class GitLogState(
    val message: String,
) {
    /** Nothing asked for yet. */
    IDLE(""),
    LOADING("Loading…"),
    LOADED(""),
    EMPTY("No commits yet."),

    /** No commits pass the filter (ADR 0039). */
    NO_MATCH("No commits match the filters."),
    FAILED("The git log could not be read."),
}

/** Why [GitLogPages.loadUntil] did not find a commit. */
internal enum class CommitMissing {
    /** The log is complete without it, e.g. as the filters hide it. */
    NOT_IN_LOG,

    /** It is not among the first [GitLogPages.SEEK_LIMIT] rows. */
    BEYOND_LIMIT,

    /** The log could not be read (a page failed, or nothing is loaded), so it cannot be looked for (ADR 0045). */
    UNREADABLE,
}
