package dev.sluide.resourcemonitor.processes

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.toKotlinDuration

/** The pids of the processes the monitor itself runs (`ps`) while they run; the listings leave them out. */
internal class HelperPids {
    private val pids = ConcurrentHashMap.newKeySet<Long>()

    fun add(pid: Long) {
        pids += pid
    }

    fun remove(pid: Long) {
        pids -= pid
    }

    operator fun contains(pid: Long): Boolean = pid in pids
}

/** The helpers of the whole module: the recorder's and the snapshotter's `ps` runs see each other. */
internal val helperPids = HelperPids()

/**
 * The [listed] descendants of [selfPid] without the helpers and their descendants, parents before children (siblings
 * by pid). A process whose parent is not listed (it ended meanwhile) is given [selfPid] as its parent.
 */
internal fun liveDescendants(
    selfPid: Long,
    listed: List<OsProcess>,
    isHelper: (Long) -> Boolean,
): List<OsProcess> {
    val pids = listed.mapTo(HashSet()) { it.pid }
    val children =
        listed
            .map { if (it.parentPid in pids) it else it.copy(parentPid = selfPid) }
            .groupBy { it.parentPid }
    val ordered = mutableListOf<OsProcess>()

    fun visit(parent: Long) {
        for (child in children[parent].orEmpty().sortedBy { it.pid }) {
            if (isHelper(child.pid)) continue
            ordered += child
            visit(child.pid)
        }
    }
    visit(selfPid)
    return ordered
}

/** The CPU time of each process since the previous call, keyed by pid and start. */
internal class CpuTimes {
    private var previous: Map<ProcessKey, Duration> = emptyMap()
    private var previousListed: Set<ProcessKey>? = null
    private var previousTime: Instant? = null

    /** Remembers [processes] at [now] and tells what each used since the previous call. */
    fun next(
        processes: List<OsProcess>,
        now: Instant,
    ): CpuReading {
        val current = processes.mapNotNull { process -> process.cpuTime?.let { process.key to it } }.toMap()
        val deltas = current.mapNotNull { (key, cpuTime) -> previous[key]?.let { key to cpuTime - it } }.toMap()
        val listedBefore = previousListed
        val started = if (listedBefore == null) emptyMap() else current.filterKeys { it !in listedBefore }
        val elapsed = previousTime?.let { elapsedBetween(it, now) }
        previous = current
        previousListed = processes.mapTo(HashSet()) { it.key }
        previousTime = now
        return CpuReading(elapsed, deltas, started)
    }
}

internal class CpuReading(
    /** The time since the previous reading; `null` for the first one. */
    val elapsed: Duration?,
    /** The CPU time each process used since the previous reading; a process seen for the first time has none. */
    val deltas: Map<ProcessKey, Duration>,
    /**
     * The whole CPU time of each process the previous reading did not list, so started since then; empty for the first
     * reading, which has nothing to compare with.
     */
    val started: Map<ProcessKey, Duration> = emptyMap(),
) {
    /** The CPU time of [key] over the interval in % of one core; `null` on first sight. */
    fun percentOf(key: ProcessKey): Double? {
        val delta = deltas[key] ?: return null
        val interval = elapsed?.takeIf { it.isPositive() } ?: return null
        return delta / interval * 100
    }
}

internal fun elapsedBetween(
    from: Instant,
    to: Instant,
): Duration =
    java.time.Duration
        .between(from, to)
        .toKotlinDuration()
