package dev.sluide.resourcemonitor.ui

import dev.sluide.resourcemonitor.processes.ProcessRow
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration

internal fun processRow(
    pid: Long,
    parentPid: Long? = 1,
    start: Instant? = Instant.parse("2026-11-30T09:00:00Z"),
    executable: String = "bash",
    label: String? = null,
) = ProcessRow(
    pid = pid,
    parentPid = parentPid,
    start = start,
    executable = executable,
    label = label,
    project = null,
    uptime = null,
    cpuTime = null,
    cpuPercent = null,
    rss = null,
)

class FormatsTest {
    @ParameterizedTest
    @CsvSource(
        "PT0S, 0:00:00",
        "PT1.9S, 0:00:01",
        "PT59S, 0:00:59",
        "PT1H1M5S, 1:01:05",
        "PT23H59M59S, 23:59:59",
        "PT24H, 1 0:00:00",
        "PT51H4M5S, 2 3:04:05",
    )
    fun `durations show as h_mm_ss, with the days in front from one day on`(
        iso: String,
        expected: String,
    ) {
        assertEquals(expected, formatDuration(Duration.parseIsoString(iso)))
    }

    @Test
    fun `unknown values show empty`() {
        assertEquals("", formatDuration(null))
        assertEquals("", formatMib(null))
        assertEquals("", formatPercent(null))
    }

    @ParameterizedTest
    @CsvSource("0, 0.0 MiB", "1048576, 1.0 MiB", "1572864, 1.5 MiB", "123456789, 117.7 MiB")
    fun `memory shows in MiB with one decimal`(
        bytes: Long,
        expected: String,
    ) {
        assertEquals(expected, formatMib(bytes))
    }

    @ParameterizedTest
    @CsvSource("0.0, 0.0", "12.345, 12.3", "12.36, 12.4", "250.0, 250.0")
    fun `percentages show with one decimal and no sign`(
        percent: Double,
        expected: String,
    ) {
        assertEquals(expected, formatPercent(percent))
    }

    @Test
    fun `a process is named by its label, else by its executable`() {
        assertEquals("Terminal 1", processName(processRow(42, label = "Terminal 1")))
        assertEquals("bash", processName(processRow(42)))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "0|Stop Terminal 1 (PID 42)? Unsaved work in it is lost.",
            "1|Stop Terminal 1 (PID 42) and its 1 child process? Unsaved work in them is lost.",
            "3|Stop Terminal 1 (PID 42) and its 3 child processes? Unsaved work in them is lost.",
        ],
    )
    fun `the stop question names the process, its pid and its descendants`(
        childCount: Int,
        expected: String,
    ) {
        assertEquals(expected, stopQuestion(processRow(42, label = "Terminal 1"), childCount))
    }

    @Test
    fun `the stop question names an unlabelled process by its executable`() {
        assertEquals(
            "Stop sleep (PID 7)? Unsaved work in it is lost.",
            stopQuestion(processRow(7, executable = "sleep"), 0),
        )
    }

    @Test
    fun `time labels show hours and minutes in the zone`() {
        val time = Instant.parse("2026-11-30T10:05:07Z")
        assertEquals("10:05", timeLabel(time, ZoneOffset.UTC))
        assertEquals("11:05", timeLabel(time, ZoneId.of("Europe/Berlin")))
    }
}
