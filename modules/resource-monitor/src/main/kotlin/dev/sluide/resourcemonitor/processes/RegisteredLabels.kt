package dev.sluide.resourcemonitor.processes

import dev.sluide.childprocesses.ChildProcessLabels
import java.time.Instant

/** The label the app registered for the process [pid] started at [start] in the app-wide registry, if any. */
internal fun registeredLabelOf(
    pid: Long,
    start: Instant?,
): ProcessLabel? = ChildProcessLabels.labelOf(pid, start)?.let { ProcessLabel(it.label, it.project) }
