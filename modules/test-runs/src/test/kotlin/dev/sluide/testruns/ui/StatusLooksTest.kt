package dev.sluide.testruns.ui

import dev.sluide.testruns.TestNodeStatus
import dev.sluide.testruns.TestRunStatus
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class StatusLooksTest {
    @Test
    fun `every status has an icon and a style of its own`() {
        val statuses = TestNodeStatus.entries
        assertEquals(statuses.size, statuses.map(::statusIcon).toSet().size)
        assertEquals(statuses.size, statuses.map(::statusStyle).toSet().size)
    }

    @ParameterizedTest
    @EnumSource(TestNodeStatus::class)
    fun `icons are Material Design 2 icons and styles are the status's name`(status: TestNodeStatus) {
        assertTrue(statusIcon(status).startsWith("mdi2"), statusIcon(status))
        assertEquals("tests-${status.name.lowercase()}", statusStyle(status))
    }

    @Test
    fun `the passed and failed icons are a check and a cross in a circle`() {
        assertEquals("mdi2c-check-circle", statusIcon(TestNodeStatus.PASSED))
        assertEquals("mdi2c-close-circle", statusIcon(TestNodeStatus.FAILED))
    }

    @Test
    fun `the run row shows running, passed, failed or stopped, and nothing before the first run`() {
        assertNull(runNodeStatus(TestRunStatus.Idle))
        assertEquals(TestNodeStatus.RUNNING, runNodeStatus(TestRunStatus.Running))
        assertEquals(TestNodeStatus.PASSED, runNodeStatus(TestRunStatus.Passed))
        assertEquals(TestNodeStatus.FAILED, runNodeStatus(TestRunStatus.Failed(101)))
        assertEquals(TestNodeStatus.FAILED, runNodeStatus(TestRunStatus.BuildFailed("error")))
        assertEquals(TestNodeStatus.FAILED, runNodeStatus(TestRunStatus.CouldNotStart("missing")))
        assertEquals(TestNodeStatus.STOPPED, runNodeStatus(TestRunStatus.Stopped))
    }
}
