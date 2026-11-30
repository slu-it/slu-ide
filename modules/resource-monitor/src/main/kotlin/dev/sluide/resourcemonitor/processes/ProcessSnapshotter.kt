package dev.sluide.resourcemonitor.processes

import java.time.Instant

/**
 * Lists Thoreau's current child process tree with CPU and memory per process. Called off the FX thread, by one thread
 * at a time: each snapshot's CPU % is measured against the previous one.
 */
internal class ProcessSnapshotter(
    private val source: ProcessSource = OsProcesses,
    private val memory: ResidentMemory = residentMemoryFor(System.getProperty("os.name")),
    private val helpers: HelperPids = helperPids,
    private val labelOf: (pid: Long, start: Instant?) -> ProcessLabel?,
) {
    private val cpuTimes = CpuTimes()

    /** The current descendants of Thoreau's process, parents before children. */
    fun snapshot(now: Instant): List<ProcessRow> {
        val processes = liveDescendants(source.selfPid, source.descendants()) { it in helpers }
        val cpu = cpuTimes.next(processes, now)
        val rss = memory.of(processes.map { it.pid })
        return processes.map { process ->
            val label = labelOf(process.pid, process.start)
            ProcessRow(
                pid = process.pid,
                parentPid = process.parentPid,
                start = process.start,
                executable = executableOf(process.command),
                label = label?.label,
                project = label?.project,
                uptime = process.start?.let { elapsedBetween(it, now) },
                cpuTime = process.cpuTime,
                cpuPercent = cpu.percentOf(process.key),
                rss = rss[process.pid],
            )
        }
    }
}
