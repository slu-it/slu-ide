package dev.sluide.resourcemonitor.sampling

import java.time.Instant

/**
 * One reading of Thoreau's JVM and its child processes, taken by the [ResourceRecorder].
 *
 * The CPU and GC values are shares of the interval since the previous sample, so the first sample of a recorder has
 * them `null`; `null` also means the platform does not report the value.
 */
internal data class JvmSample(
    val time: Instant,
    /** Thoreau's process CPU time over the interval, in % of all cores (0..100). */
    val processCpu: Double?,
    /**
     * The CPU time the current descendants used over the interval, in % of all cores: for each one listed in the previous
     * sample too (same pid and start) its CPU time since then, for each one started since its whole CPU time. A process
     * that ended between two samples is not listed, so its last interval is lost (an accepted undercount).
     */
    val childrenCpu: Double?,
    /** The whole machine's CPU load, in % (0..100). */
    val machineCpu: Double?,
    /** Bytes. */
    val heapUsed: Long,
    /** Bytes. */
    val heapCommitted: Long,
    /** Bytes; `null` when the heap has no defined maximum. */
    val heapMax: Long?,
    /** Bytes. */
    val nonHeapUsed: Long,
    /** Thoreau's resident set size in bytes; `null` when unknown. */
    val rss: Long?,
    val threads: Int,
    /** The time the collectors spent over the interval, in % of the interval. */
    val gcPercent: Double?,
)
