package dev.sluide.editors.markdown.tables

import java.lang.management.ManagementFactory
import kotlin.test.assertTrue

private fun cpuNanos(block: () -> Unit): Long {
    val bean = ManagementFactory.getThreadMXBean()
    val before = bean.currentThreadCpuTime
    block()
    return bean.currentThreadCpuTime - before
}

/**
 * Runs [action] on [build] of a size and of twice that size and asserts that the thread's CPU time grew at most about
 * threefold (`docs/testing.md`, "Time limits"); the best of three runs each, after warming up.
 */
internal fun assertGrowsLinearly(
    build: (Int) -> String,
    size: Int = 40_000,
    action: (String) -> Unit,
) {
    val small = build(size)
    val large = build(size * 2)
    repeat(2) { action(small) }
    val smallTime = (1..3).minOf { cpuNanos { action(small) } }
    val largeTime = (1..3).minOf { cpuNanos { action(large) } }
    assertTrue(
        largeTime <= 3.5 * smallTime + 5_000_000,
        "2x the input took ${largeTime / 1000} us after ${smallTime / 1000} us",
    )
}
