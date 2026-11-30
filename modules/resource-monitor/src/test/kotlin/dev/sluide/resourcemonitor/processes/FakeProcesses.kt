package dev.sluide.resourcemonitor.processes

import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal val START: Instant = Instant.parse("2026-11-30T09:00:00Z")

/**
 * A process tree as `ProcessHandle.current().descendants()` reports it: every process's parent is Thoreau ([selfPid])
 * or another listed process, except when the parent ended between the listing and the parent lookup (then the parent
 * is not listed, or unknown). [listed] is mutable so a test can let time pass.
 */
internal class FakeProcesses(
    override val selfPid: Long = 1000,
    var listed: List<OsProcess> = emptyList(),
) : ProcessSource {
    override fun descendants(): List<OsProcess> = listed
}

internal fun process(
    pid: Long,
    parentPid: Long? = 1000,
    start: Instant? = START,
    command: String? = "/usr/bin/sleep",
    cpuTime: Duration? = 1.seconds,
) = OsProcess(pid, parentPid, start, command, cpuTime)
