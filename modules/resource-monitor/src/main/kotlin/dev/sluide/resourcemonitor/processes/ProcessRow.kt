package dev.sluide.resourcemonitor.processes

import java.time.Instant
import kotlin.time.Duration

/** What Thoreau knows about one of its child processes: a name for the user and the project it belongs to. */
internal data class ProcessLabel(
    val label: String,
    val project: String?,
)

/**
 * One current descendant of Thoreau's process, as the [ProcessSnapshotter] lists it.
 *
 * [parentPid] is the parent's pid, or Thoreau's own pid when the parent is not among the listed descendants (it ended
 * meanwhile), so such a process shows at the top level. [executable] is the basename of the executable only: command
 * arguments can hold secrets and are never read.
 */
internal data class ProcessRow(
    val pid: Long,
    val parentPid: Long?,
    val start: Instant?,
    /** The basename of the executable, "?" when the platform does not report it. */
    val executable: String,
    val label: String?,
    val project: String?,
    val uptime: Duration?,
    val cpuTime: Duration?,
    /** CPU time since the previous snapshot of the same pid and start, in % of one core (like `top`); `null` on first sight. */
    val cpuPercent: Double?,
    /** Resident set size in bytes. */
    val rss: Long?,
)
