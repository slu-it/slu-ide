package dev.sluide.git

import java.nio.file.Path

/** The repository followed; what its cycles found last is kept here and used on the thread `sluide-git` only. */
internal class GitStatusTarget(
    val root: Path,
    /** The counts of [GitStatusService.gitChanges] and [GitStatusService.forcedChanges] the last cycle took. */
    var handledChanges: Long,
    var handledForced: Long,
) {
    /** Whether a cycle ran for it; the first takes the stamp of the state without counting a change. */
    var cycled = false

    /**
     * The stamp of the trust check's inputs taken before it last ran again and allowed git; `null`: run it on the
     * next change.
     */
    var trustStamp: String? = null

    /**
     * The stamp of the state taken before [GitStatusService.gitFolderChanged] last counted (or the first
     * cycle); `null`: changed.
     */
    var stateStamp: String? = null
}

/** A git write going on (ADR 0062): what waits for its end; [status] if [GitStatusService.refresh] waits too. */
internal class GitStatusHold(
    val status: Boolean,
) {
    /** Whether a cycle waited for it (logged once). */
    @Volatile var deferred = false

    /** Whether the editor's diffs wait for its end, as what the trust check reads changed (logged once). */
    @Volatile var diffsWait = false
}

/** What a cycle found out about `.git` before it runs anything: what changed since the last one. */
internal class GitStatusChanges(
    val changes: Long,
    val trustChanged: Boolean,
    val stateChanged: Boolean,
    val stateStamp: String?,
    val trustStamp: String? = null,
)
