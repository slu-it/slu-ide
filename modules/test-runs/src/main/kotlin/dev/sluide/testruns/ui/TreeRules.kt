package dev.sluide.testruns.ui

import dev.sluide.testruns.TestNodeKind
import dev.sluide.testruns.TestNodeStatus

/**
 * Whether a node of [kind] with [status] shows while Hide Passed is on, [shownChildren] of its children showing: a test
 * unless it passed; a suite or module while a child shows or it failed or crashed itself.
 */
internal fun shownWhilePassedHidden(
    kind: TestNodeKind,
    status: TestNodeStatus,
    shownChildren: Int,
): Boolean =
    if (kind == TestNodeKind.TEST) status != TestNodeStatus.PASSED else shownChildren > 0 || failedItself(status)

/** Whether a node whose status became [status] is expanded, with the nodes above it. */
internal fun expandsOn(status: TestNodeStatus): Boolean = failedItself(status)

/**
 * Whether a suite is expanded while the run has [suites] suites; [holdsFailure] when a test in it failed or it crashed
 * (a suite shows running until it ends, whatever its tests did).
 */
internal fun suiteExpanded(
    suites: Int,
    holdsFailure: Boolean,
): Boolean = suites == 1 || holdsFailure

private fun failedItself(status: TestNodeStatus) = status == TestNodeStatus.FAILED || status == TestNodeStatus.CRASHED
