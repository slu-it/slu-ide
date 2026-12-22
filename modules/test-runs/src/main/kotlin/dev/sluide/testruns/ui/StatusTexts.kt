package dev.sluide.testruns.ui

import dev.sluide.testruns.TestRunStatus
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** The widest regular values of the status text, for its fixed width (ADR 0207). */
internal val STATUS_WIDEST =
    listOf("Running… 9999 passed, 999 failed, 999 ignored", "9999 passed, 999 failed, 999 ignored · 59 min 59 s")

/**
 * The status text of the Tests tab's toolbar for a run with [status], the counts so far and its [total] time (`null`
 * while it runs): empty before the first run.
 */
internal fun statusText(
    status: TestRunStatus,
    passed: Int,
    failed: Int,
    ignored: Int,
    total: Duration?,
): String {
    val counts =
        listOf(passed to "passed", failed to "failed", ignored to "ignored")
            .filter { (count, _) -> count > 0 }
            .joinToString(", ") { (count, word) -> "$count $word" }
    val time = total?.let(::timeText).orEmpty()
    return when (status) {
        TestRunStatus.Idle -> {
            ""
        }

        TestRunStatus.Running -> {
            if (counts.isEmpty()) "Running…" else "Running… $counts"
        }

        TestRunStatus.Passed -> {
            "${counts.ifEmpty { "No tests" }} · $time"
        }

        is TestRunStatus.Failed -> {
            val exit = if (failed > 0) "" else " · exit code ${status.exitCode}"
            "${counts.ifEmpty { "No tests" }}$exit · $time"
        }

        is TestRunStatus.BuildFailed -> {
            if (counts.isEmpty()) status.headline else "${status.headline} · $counts · $time"
        }

        TestRunStatus.Stopped -> {
            "Stopped"
        }

        is TestRunStatus.CouldNotStart -> {
            "Could not start: ${status.message}"
        }
    }
}

/**
 * The time of a test that took [duration], next to its name: hundredths of a second below 10 s, then as a run's time;
 * `null` below a hundredth.
 */
internal fun durationText(duration: Duration): String? {
    if (duration < 10.milliseconds) return null
    val hundredths = (duration.inWholeMilliseconds + 5) / 10
    return if (hundredths < 1000) {
        "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')} s"
    } else {
        timeText(duration)
    }
}

/** A run's time: tenths of a second below a minute, then whole minutes and seconds. */
private fun timeText(time: Duration): String {
    val tenths = (time.inWholeMilliseconds + 50) / 100
    return if (tenths < 600) "${tenths / 10}.${tenths % 10} s" else "${tenths / 600} min ${tenths % 600 / 10} s"
}
