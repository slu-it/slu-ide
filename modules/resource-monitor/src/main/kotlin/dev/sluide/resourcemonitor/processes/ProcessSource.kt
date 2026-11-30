package dev.sluide.resourcemonitor.processes

import java.time.Instant
import kotlin.jvm.optionals.getOrNull
import kotlin.time.Duration
import kotlin.time.toKotlinDuration

/** A process as the OS reports it; a process is identified by its pid and start together (pids are reused). */
internal data class OsProcess(
    val pid: Long,
    val parentPid: Long?,
    val start: Instant?,
    /** The executable's path (`ProcessHandle.Info.command`), never its arguments. */
    val command: String?,
    val cpuTime: Duration?,
) {
    val key: ProcessKey get() = ProcessKey(pid, start)
}

internal data class ProcessKey(
    val pid: Long,
    val start: Instant?,
)

/** The OS's view of Thoreau's process tree; tests replace it. */
internal interface ProcessSource {
    val selfPid: Long

    /** Every current descendant of Thoreau's process, in any order. */
    fun descendants(): List<OsProcess>
}

internal object OsProcesses : ProcessSource {
    override val selfPid: Long = ProcessHandle.current().pid()

    override fun descendants(): List<OsProcess> =
        ProcessHandle
            .current()
            .descendants()
            .map(::osProcessOf)
            .toList()
}

internal fun osProcessOf(handle: ProcessHandle): OsProcess {
    val info = handle.info()
    return OsProcess(
        pid = handle.pid(),
        parentPid = handle.parent().getOrNull()?.pid(),
        start = info.startInstant().getOrNull(),
        command = info.command().getOrNull(),
        cpuTime = info.totalCpuDuration().getOrNull()?.toKotlinDuration(),
    )
}

/** The basename of [command], "?" when it is unknown or empty. */
internal fun executableOf(command: String?): String {
    val name = command?.substringAfterLast('/')
    return if (name.isNullOrEmpty()) "?" else name
}
