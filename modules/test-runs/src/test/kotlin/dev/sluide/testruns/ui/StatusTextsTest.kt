package dev.sluide.testruns.ui

import dev.sluide.testruns.TestRunStatus
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds

internal class StatusTextsTest {
    private fun text(
        status: TestRunStatus,
        passed: Int = 0,
        failed: Int = 0,
        ignored: Int = 0,
        total: Duration? = null,
    ) = statusText(status, passed, failed, ignored, total)

    @Test
    fun `nothing ran yet shows nothing`() {
        assertEquals("", text(TestRunStatus.Idle))
    }

    @Test
    fun `a running run shows its counts so far, only those above zero`() {
        assertEquals("Running…", text(TestRunStatus.Running))
        assertEquals("Running… 12 passed, 1 failed", text(TestRunStatus.Running, passed = 12, failed = 1))
        assertEquals("Running… 2 ignored", text(TestRunStatus.Running, ignored = 2))
    }

    @Test
    fun `an ended run shows its counts and its time`() {
        assertEquals(
            "12 passed, 1 failed, 2 ignored · 4.2 s",
            text(TestRunStatus.Failed(101), passed = 12, failed = 1, ignored = 2, total = 4200.milliseconds),
        )
        assertEquals("3 passed · 0.4 s", text(TestRunStatus.Passed, passed = 3, total = 380.milliseconds))
    }

    @Test
    fun `a passed run without tests says so`() {
        assertEquals("No tests · 0.3 s", text(TestRunStatus.Passed, total = 300.milliseconds))
    }

    @Test
    fun `a failed run without failed tests names its exit code`() {
        assertEquals(
            "3 passed · exit code 101 · 1.0 s",
            text(TestRunStatus.Failed(101), passed = 3, total = 1000.milliseconds),
        )
        assertEquals("No tests · exit code 2 · 0.1 s", text(TestRunStatus.Failed(2), total = 100.milliseconds))
    }

    @Test
    fun `a build failure shows its headline, with the counts and the time when tests ran`() {
        val collection = TestRunStatus.BuildFailed("test_b.py", "Collection failed")
        assertEquals("Build failed", text(TestRunStatus.BuildFailed("error[E0425]"), total = 1200.ms))
        assertEquals("Collection failed", text(collection, total = 1200.ms))
        assertEquals("Collection failed · 3 passed · 1.2 s", text(collection, passed = 3, total = 1200.ms))
        assertEquals("Collection failed · 1 ignored · 1.2 s", text(collection, ignored = 1, total = 1200.ms))
    }

    @Test
    fun `a stop and a failed start say what happened, without counts`() {
        assertEquals("Stopped", text(TestRunStatus.Stopped, passed = 1, total = 1.ms))
        assertEquals(
            "Could not start: No such file",
            text(TestRunStatus.CouldNotStart("No such file"), total = 1.ms),
        )
    }

    @ParameterizedTest
    @CsvSource(
        "0, 0.0 s",
        "49, 0.0 s",
        "50, 0.1 s",
        "59949, 59.9 s",
        "59950, 1 min 0 s",
        "65300, 1 min 5 s",
        "3725000, 62 min 5 s",
    )
    fun `the time has a tenth of a second below a minute, then minutes and seconds`(
        millis: Long,
        shown: String,
    ) {
        assertEquals("1 passed · $shown", text(TestRunStatus.Passed, passed = 1, total = millis.milliseconds))
    }

    @Test
    fun `the widest regular values are what a large run shows`() {
        assertEquals(
            STATUS_WIDEST,
            listOf(
                text(TestRunStatus.Running, 9999, 999, 999),
                text(TestRunStatus.Failed(101), 9999, 999, 999, 3_599_000.milliseconds),
            ),
        )
    }

    @ParameterizedTest
    @CsvSource(
        "0,",
        "9999,",
        "10000, 0.01 s",
        "14999, 0.01 s",
        "15000, 0.02 s",
        "420000, 0.42 s",
        "1000000, 1.00 s",
        "9994999, 9.99 s",
        "9995000, 10.0 s",
        "12340000, 12.3 s",
        "65300000, 1 min 5 s",
    )
    fun `a test's time has two decimals below 10 s, then as the run's time, and shows from a hundredth on`(
        micros: Long,
        shown: String?,
    ) {
        assertEquals(shown, durationText(micros.microseconds))
    }

    private val Int.ms get() = milliseconds
}
