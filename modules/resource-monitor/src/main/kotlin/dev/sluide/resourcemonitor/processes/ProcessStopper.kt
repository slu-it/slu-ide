package dev.sluide.resourcemonitor.processes

import java.time.Instant
import kotlin.jvm.optionals.getOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val log = System.getLogger(ProcessStopper::class.java.name)

/**
 * Stops a child process and its descendants: SIGTERM (`destroy()`) first, and whatever still runs after [grace] gets
 * `destroyForcibly()`. Blocks up to [grace], so it is called off the FX thread.
 */
internal class ProcessStopper(
    private val grace: Duration = 5.seconds,
    private val find: (pid: Long) -> ProcessHandle? = { ProcessHandle.of(it).getOrNull() },
    private val pollInterval: Duration = 50.milliseconds,
) {
    /**
     * Stops the process [pid] started at [start] and its descendants, the descendants first; nothing when [pid] is no
     * longer that process. Each process ends with an INFO line naming its executable and pid.
     */
    fun stop(
        pid: Long,
        start: Instant?,
    ) {
        val root = find(pid)?.takeIf { startOf(it) == start } ?: return
        // descendants() gives children before grandchildren, so the reversed list starts with the deepest.
        val handles = root.descendants().toList().reversed() + root
        val targets = handles.map(::osProcessOf)
        handles.forEach { it.destroy() }
        val deadline = System.nanoTime() + grace.inWholeNanoseconds
        while (targets.any { running(it) != null } && System.nanoTime() < deadline) {
            Thread.sleep(pollInterval.inWholeMilliseconds)
        }
        // Decided for all before any is killed: a shell waiting for a killed child would end on its own meanwhile.
        val survivors = targets.map(::running)
        for ((target, survivor) in targets.zip(survivors)) {
            val executable = executableOf(target.command)
            val message =
                when {
                    survivor == null -> "Stopped $executable (pid ${target.pid})"

                    survivor.destroyForcibly() -> "Stopped $executable (pid ${target.pid}) by force"

                    // false also when it ended on its own meanwhile (a shell whose killed child it waited for)
                    running(target) == null -> "Stopped $executable (pid ${target.pid})"

                    else -> "Could not stop $executable (pid ${target.pid})"
                }
            log.log(System.Logger.Level.INFO, message)
        }
    }

    /** The handle of [target] while it runs: its pid alive with the same start (pids are reused). */
    private fun running(target: OsProcess): ProcessHandle? =
        find(target.pid)?.takeIf { it.isAlive && startOf(it) == target.start }

    private fun startOf(handle: ProcessHandle): Instant? = handle.info().startInstant().getOrNull()
}
