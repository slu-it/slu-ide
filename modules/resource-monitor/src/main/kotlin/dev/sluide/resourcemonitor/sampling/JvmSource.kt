package dev.sluide.resourcemonitor.sampling

import java.lang.management.ManagementFactory

/** The JVM's counters at one moment, raw as the management beans report them (-1 and negative loads included). */
internal data class JvmReading(
    /** The process's CPU time since its start; -1 when not reported. */
    val processCpuNanos: Long,
    val processors: Int,
    /** `OperatingSystemMXBean.cpuLoad`: 0..1, negative when not available. */
    val machineCpuLoad: Double,
    val heapUsed: Long,
    val heapCommitted: Long,
    /** -1 when undefined. */
    val heapMax: Long,
    val nonHeapUsed: Long,
    val threads: Int,
    /** Each collector's collection time since the start; -1 for one that does not report it. */
    val gcMillis: List<Long>,
)

/** Where the sampler gets the JVM's counters; tests replace it. */
internal fun interface JvmSource {
    fun read(): JvmReading
}

internal object ManagementJvmSource : JvmSource {
    override fun read(): JvmReading {
        // OpenJDK's bean is com.sun.management's on every OS, with the process CPU time and the machine load.
        val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
        val memory = ManagementFactory.getMemoryMXBean()
        val heap = memory.heapMemoryUsage
        return JvmReading(
            processCpuNanos = os.processCpuTime,
            processors = os.availableProcessors,
            machineCpuLoad = os.cpuLoad,
            heapUsed = heap.used,
            heapCommitted = heap.committed,
            heapMax = heap.max,
            nonHeapUsed = memory.nonHeapMemoryUsage.used,
            threads = ManagementFactory.getThreadMXBean().threadCount,
            gcMillis = ManagementFactory.getGarbageCollectorMXBeans().map { it.collectionTime },
        )
    }
}
