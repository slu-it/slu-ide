package dev.sluide.testruns.ui

import dev.sluide.testruns.TestNodeKind
import dev.sluide.testruns.TestNodeStatus
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.Test
import kotlin.test.assertEquals

internal class TreeRulesTest {
    @ParameterizedTest
    @CsvSource(
        "PASSED, false",
        "FAILED, true",
        "IGNORED, true",
        "RUNNING, true",
        "CRASHED, true",
        "STOPPED, true",
    )
    fun `with Hide Passed a test shows unless it passed`(
        status: TestNodeStatus,
        shown: Boolean,
    ) {
        assertEquals(shown, shownWhilePassedHidden(TestNodeKind.TEST, status, 0))
    }

    @ParameterizedTest
    @CsvSource(
        "SUITE, PASSED, 0, false",
        "SUITE, RUNNING, 0, false",
        "SUITE, STOPPED, 0, false",
        "MODULE, IGNORED, 0, false",
        "MODULE, PASSED, 1, true",
        "SUITE, RUNNING, 2, true",
        "SUITE, CRASHED, 0, true",
        "MODULE, FAILED, 0, true",
    )
    fun `with Hide Passed a suite or module shows while a child shows or it failed itself`(
        kind: TestNodeKind,
        status: TestNodeStatus,
        shownChildren: Int,
        shown: Boolean,
    ) {
        assertEquals(shown, shownWhilePassedHidden(kind, status, shownChildren))
    }

    @ParameterizedTest
    @EnumSource(TestNodeStatus::class)
    fun `a node that fails or crashes is expanded`(status: TestNodeStatus) {
        assertEquals(status == TestNodeStatus.FAILED || status == TestNodeStatus.CRASHED, expandsOn(status))
    }

    @Test
    fun `the only suite is expanded, one of several only when it holds a failure`() {
        assertEquals(true, suiteExpanded(1, holdsFailure = false))
        assertEquals(false, suiteExpanded(2, holdsFailure = false))
        assertEquals(true, suiteExpanded(2, holdsFailure = true))
    }
}
