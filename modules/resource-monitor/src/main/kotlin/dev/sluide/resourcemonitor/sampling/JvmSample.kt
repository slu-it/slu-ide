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
    /** The summed CPU time of the current descendants over the interval, in % of all cores. */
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
