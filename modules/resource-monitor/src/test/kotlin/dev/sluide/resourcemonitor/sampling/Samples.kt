package dev.sluide.resourcemonitor.sampling

import java.time.Instant

internal val T0: Instant = Instant.parse("2026-11-30T10:00:00Z")

/** A sample at [time] whose only meaningful value is [processCpu]; the rest are fixed placeholders. */
internal fun sampleAt(
    time: Instant,
    processCpu: Double? = 1.0,
): JvmSample =
    JvmSample(
        time = time,
        processCpu = processCpu,
        childrenCpu = null,
        machineCpu = null,
        heapUsed = 1,
        heapCommitted = 2,
        heapMax = 3,
        nonHeapUsed = 4,
        rss = 5,
        threads = 6,
        gcPercent = null,
    )
