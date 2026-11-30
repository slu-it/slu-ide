package dev.sluide.resourcemonitor.processes

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinDuration

class ProcessSnapshotterTest {
    private val processes = FakeProcesses()
    private val memoryCalls = mutableListOf<Collection<Long>>()
    private val helpers = HelperPids()

    private fun snapshotter(labels: Map<ProcessKey, ProcessLabel> = emptyMap()) =
        ProcessSnapshotter(
            source = processes,
            memory = { pids ->
                memoryCalls += pids
                pids.associateWith { it * 1000 }
            },
            helpers = helpers,
        ) { pid, start -> labels[ProcessKey(pid, start)] }

    @Test
    fun `a row tells the process, its label, its uptime, cpu time and memory`() {
        processes.listed =
            listOf(process(11, start = START, command = "/opt/homebrew/bin/node", cpuTime = 7.seconds))
        val labels = mapOf(ProcessKey(11, START) to ProcessLabel("Terminal 1", "slu-ide"))

        val rows = snapshotter(labels).snapshot(START.plusSeconds(3600))

        assertEquals(
            listOf(
                ProcessRow(
                    pid = 11,
                    parentPid = 1000,
                    start = START,
                    executable = "node",
                    label = "Terminal 1",
                    project = "slu-ide",
                    uptime = 1.hours,
                    cpuTime = 7.seconds,
                    cpuPercent = null,
                    rss = 11_000,
                ),
            ),
            rows,
        )
        assertEquals(listOf(listOf(11L)), memoryCalls.map { it.toList() })
    }

    @Test
    fun `a label registered for another start is not this process's`() {
        processes.listed = listOf(process(12, start = START.plusSeconds(5)))
        val labels = mapOf(ProcessKey(12, START) to ProcessLabel("Terminal 1", null))

        val row = snapshotter(labels).snapshot(START.plusSeconds(10)).single()

        assertEquals(null to null, row.label to row.project)
        assertEquals(5.seconds, row.uptime)
    }

    @Test
    fun `a process without start or command has no uptime and executable question mark`() {
        processes.listed = listOf(process(13, start = null, command = null, cpuTime = null))

        val row = snapshotter().snapshot(START).single()

        assertEquals(Triple("?", null, null), Triple(row.executable, row.uptime, row.cpuTime))
    }

    @Test
    fun `the cpu percent is measured against the previous snapshot of the same process`() {
        val snapshotter = snapshotter()
        val reused = START.plusSeconds(1)
        processes.listed = listOf(process(14, cpuTime = 1.seconds), process(15, cpuTime = 1.seconds))
        snapshotter.snapshot(START.plusSeconds(10))
        // 15 ended and its pid was reused by another process.
        processes.listed = listOf(process(14, cpuTime = 2.seconds), process(15, start = reused, cpuTime = 5.seconds))

        val rows = snapshotter.snapshot(START.plusSeconds(12))

        assertEquals(listOf(14L to 50.0, 15L to null), rows.map { it.pid to it.cpuPercent })
    }

    @Test
    fun `helpers are left out of the rows and of the memory lookup`() {
        processes.listed = listOf(process(21), process(24))
        helpers.add(24)

        val rows = snapshotter().snapshot(START)

        assertEquals(listOf(21L), rows.map { it.pid })
        assertEquals(listOf(21L), memoryCalls.single().toList())
    }

    @Test
    fun `a process handle gives pid, parent, start, command and cpu time`() {
        val self = ProcessHandle.current()
        val cpuBefore =
            self
                .info()
                .totalCpuDuration()
                .orElseThrow()
                .toKotlinDuration()

        val process = osProcessOf(self)

        val cpuAfter =
            self
                .info()
                .totalCpuDuration()
                .orElseThrow()
                .toKotlinDuration()
        assertEquals(
            OsProcess(
                self.pid(),
                self.parent().orElseThrow().pid(),
                self.info().startInstant().orElseThrow(),
                self.info().command().orElseThrow(),
                null,
            ),
            process.copy(cpuTime = null),
        )
        assertTrue(
            process.cpuTime != null && process.cpuTime in cpuBefore..cpuAfter,
            "CPU ${process.cpuTime} in $cpuBefore..$cpuAfter",
        )
    }

    @ParameterizedTest
    @CsvSource(
        "/opt/homebrew/bin/node, node",
        "sleep, sleep",
        "'', ?",
        "/usr/bin/, ?",
    )
    fun `the executable is the basename of the command, question mark when there is none`(
        command: String,
        executable: String,
    ) {
        assertEquals(executable, executableOf(command))
    }
}
