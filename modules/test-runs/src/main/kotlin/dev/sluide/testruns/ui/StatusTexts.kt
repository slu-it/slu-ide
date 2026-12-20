package dev.sluide.testruns.ui

import dev.sluide.testruns.TestRunStatus
import kotlin.time.Duration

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
            "Build failed"
        }

        TestRunStatus.Stopped -> {
            "Stopped"
        }

        is TestRunStatus.CouldNotStart -> {
            "Could not start: ${status.message}"
        }
    }
}

/** A run's time: tenths of a second below a minute, then whole minutes and seconds. */
private fun timeText(time: Duration): String {
    val tenths = (time.inWholeMilliseconds + 50) / 100
    return if (tenths < 600) "${tenths / 10}.${tenths % 10} s" else "${tenths / 600} min ${tenths % 600 / 10} s"
}
