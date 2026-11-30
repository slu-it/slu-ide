package dev.sluide.resourcemonitor.ui

import dev.sluide.resourcemonitor.processes.ProcessRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration

internal const val BYTES_PER_MIB = 1024.0 * 1024.0
private val HOURS_MINUTES: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** `h:mm:ss`, or `d h:mm:ss` from one day on; empty when unknown. */
internal fun formatDuration(duration: Duration?): String {
    if (duration == null) return ""
    return duration.toComponents { days, hours, minutes, seconds, _ ->
        val time = "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
        if (days > 0) "$days $time" else time
    }
}

/** Bytes in MiB with one decimal, e.g. "12.5 MiB"; empty when unknown. */
internal fun formatMib(bytes: Long?): String =
    if (bytes == null) "" else "%.1f MiB".format(Locale.ROOT, bytes / BYTES_PER_MIB)

/** A percentage with one decimal, without the sign; empty when unknown. */
internal fun formatPercent(percent: Double?): String = if (percent == null) "" else "%.1f".format(Locale.ROOT, percent)

/** The name of [row] for the user: its registered label, else its executable. */
internal fun processName(row: ProcessRow): String = row.label ?: row.executable

/** The question of Stop Process… for [row], which has [childCount] descendants. */
internal fun stopQuestion(
    row: ProcessRow,
    childCount: Int,
): String {
    val process = "${processName(row)} (PID ${row.pid})"
    return when (childCount) {
        0 -> "Stop $process? Unsaved work in it is lost."
        1 -> "Stop $process and its 1 child process? Unsaved work in them is lost."
        else -> "Stop $process and its $childCount child processes? Unsaved work in them is lost."
    }
}

/** The label of a time axis tick, `HH:mm` in [zone], for every span: seconds would change with every sample. */
internal fun timeLabel(
    time: Instant,
    zone: ZoneId,
): String = HOURS_MINUTES.format(time.atZone(zone))
