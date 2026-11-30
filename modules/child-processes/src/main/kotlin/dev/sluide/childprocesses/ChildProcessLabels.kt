package dev.sluide.childprocesses

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** How the app names one of its child processes: [label] (e.g. "Terminal 1"), and the [project] it runs for. */
data class ChildProcessLabel(
    val label: String,
    val project: String?,
)

/**
 * The labels of the app's running child processes, for the Resource Monitor (ADR 0202), so that it shows
 * "Terminal 1" next to a pid instead of only the executable. A process is identified by its pid and its start
 * instant, so a reused pid finds no label of an ended process.
 *
 * A label names a process the way the app already shows it (a tab name, a run's name such as "Gradle" or "Script:
 * deploy.sh"). It never contains arguments, neither those the user typed nor those read from the process, because
 * they can carry secrets. Thread-safe.
 */
object ChildProcessLabels {
    /** Compared by identity, so that an older registration of the same pid never removes a newer one. */
    private class Entry(
        val start: Instant?,
        val label: ChildProcessLabel,
    )

    // Written by the FX thread, pty threads and server starters; exits clear it on whatever thread completes onExit()
    // (the JDK completes it asynchronously, e.g. on a common-pool thread).
    private val entries = ConcurrentHashMap<Long, Entry>()

    /**
     * Labels [process] until the returned handle is closed or the process ends ([ProcessHandle.onExit]), whichever
     * comes first. Registering a pid again replaces its label; closing the older handle then keeps the newer one.
     * Closing twice does nothing more.
     */
    fun register(
        process: ProcessHandle,
        label: String,
        project: String?,
    ): AutoCloseable {
        val pid = process.pid()
        val entry = Entry(process.info().startInstant().orElse(null), ChildProcessLabel(label, project))
        val remove = AutoCloseable { entries.remove(pid, entry) }
        entries[pid] = entry
        // After the put, so that a removal never comes before it: onExit() completes asynchronously, and when it has
        // completed already (the process has ended), thenRun runs the removal right away on this thread.
        process.onExit().thenRun(remove::close)
        return remove
    }

    /**
     * The label of the process with [pid] whose start instant is [start]; `null` when none is registered, or when
     * [start] differs from the registered process's start instant (the pid was reused). When the registered process
     * has no start instant, or [start] is `null`, the pid alone decides.
     */
    fun labelOf(
        pid: Long,
        start: Instant?,
    ): ChildProcessLabel? =
        entries[pid]?.takeIf { entry -> start == null || entry.start == null || entry.start == start }?.label
}
