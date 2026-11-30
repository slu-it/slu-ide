package dev.sluide.resourcemonitor.sampling

import dev.sluide.resourcemonitor.processes.CpuTimes
import dev.sluide.resourcemonitor.processes.HelperPids
import dev.sluide.resourcemonitor.processes.OsProcesses
import dev.sluide.resourcemonitor.processes.ProcessSource
import dev.sluide.resourcemonitor.processes.elapsedBetween
import dev.sluide.resourcemonitor.processes.helperPids
import dev.sluide.resourcemonitor.processes.liveDescendants
import dev.sluide.resourcemonitor.processes.residentMemoryFor
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

/** How many samples one reading of Thoreau's own RSS lasts on the OS named [osName]: `ps` on macOS runs every third. */
internal fun rssEveryFor(osName: String): Int = if (osName.startsWith("Mac")) 3 else 1

/** Thoreau's own RSS from the reader of this OS. */
private fun ownRss(): () -> Long? {
    val memory = residentMemoryFor(System.getProperty("os.name"))
    val self = OsProcesses.selfPid
    return { memory.of(listOf(self))[self] }
}

/**
 * Turns the JVM's counters and the child processes' CPU times into [JvmSample]s, each measured against the previous
 * one. Used by one thread at a time (the recorder's).
 */
internal class JvmSampler(
    private val jvm: JvmSource = ManagementJvmSource,
    private val processes: ProcessSource = OsProcesses,
    private val helpers: HelperPids = helperPids,
    private val rss: () -> Long? = ownRss(),
    private val rssEvery: Int = rssEveryFor(System.getProperty("os.name")),
) {
    private val childCpu = CpuTimes()
    private var previous: JvmReading? = null
    private var previousTime: Instant? = null
    private var count = 0
    private var lastRss: Long? = null

    fun sample(now: Instant): JvmSample {
        val reading = jvm.read()
        val children = childCpu.next(liveDescendants(processes.selfPid, processes.descendants()) { it in helpers }, now)
        val interval = previousTime?.let { elapsedBetween(it, now) }?.takeIf { it.isPositive() }
        val before = previous
        val childrenTime = (children.deltas.values + children.started.values).fold(Duration.ZERO, Duration::plus)
        if (count % rssEvery == 0) lastRss = rss()
        count++
        previous = reading
        previousTime = now
        return JvmSample(
            time = now,
            processCpu = shareOf(cpuTimeOf(reading), before?.let(::cpuTimeOf), interval)?.div(reading.processors),
            childrenCpu = shareOf(childrenTime, Duration.ZERO, interval)?.div(reading.processors),
            machineCpu = reading.machineCpuLoad.takeIf { it >= 0 }?.times(100),
            heapUsed = reading.heapUsed,
            heapCommitted = reading.heapCommitted,
            heapMax = reading.heapMax.takeIf { it >= 0 },
            nonHeapUsed = reading.nonHeapUsed,
            rss = lastRss,
            threads = reading.threads,
            gcPercent = shareOf(gcTimeOf(reading), before?.let(::gcTimeOf), interval),
        )
    }

    private fun cpuTimeOf(reading: JvmReading): Duration? = reading.processCpuNanos.takeIf { it >= 0 }?.nanoseconds

    /** The summed time of the collectors that report one; `null` when none does. */
    private fun gcTimeOf(reading: JvmReading): Duration? {
        val reported = reading.gcMillis.filter { it >= 0 }
        return if (reported.isEmpty()) null else reported.sum().milliseconds
    }

    /** The time from [before] to [now] in % of [interval]; `null` when one of them is missing. */
    private fun shareOf(
        now: Duration?,
        before: Duration?,
        interval: Duration?,
    ): Double? {
        if (now == null || before == null || interval == null) return null
        return (now - before) / interval * 100
    }
}
