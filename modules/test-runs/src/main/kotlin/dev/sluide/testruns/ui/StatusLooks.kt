package dev.sluide.testruns.ui

import dev.sluide.testruns.TestNodeStatus
import dev.sluide.testruns.TestRunStatus

/** The Ikonli Material Design 2 icon of a node with [status] in the results tree. */
internal fun statusIcon(status: TestNodeStatus): String =
    when (status) {
        TestNodeStatus.RUNNING -> "mdi2p-progress-clock"
        TestNodeStatus.PASSED -> "mdi2c-check-circle"
        TestNodeStatus.FAILED -> "mdi2c-close-circle"
        TestNodeStatus.IGNORED -> "mdi2m-minus-circle-outline"
        TestNodeStatus.CRASHED -> "mdi2a-alert-circle"
        TestNodeStatus.STOPPED -> "mdi2s-stop-circle-outline"
    }

/** The style class of a node's status icon, which colours it (`tests-view.css`). */
internal fun statusStyle(status: TestNodeStatus): String = "tests-${status.name.lowercase()}"

/** The status the run row shows for a run with [status]; `null` before the first run. */
internal fun runNodeStatus(status: TestRunStatus): TestNodeStatus? =
    when (status) {
        TestRunStatus.Idle -> null
        TestRunStatus.Running -> TestNodeStatus.RUNNING
        TestRunStatus.Passed -> TestNodeStatus.PASSED
        is TestRunStatus.Failed, is TestRunStatus.BuildFailed, is TestRunStatus.CouldNotStart -> TestNodeStatus.FAILED
        TestRunStatus.Stopped -> TestNodeStatus.STOPPED
    }
