package dev.sluide.resourcemonitor.processes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class DescendantsTest {
    private fun live(
        vararg listed: OsProcess,
        helpers: Set<Long> = emptySet(),
    ) = liveDescendants(1000, listed.toList()) { it in helpers }.map { it.pid to it.parentPid }

    @Test
    fun `parents come before their children, siblings by pid`() {
        // descendants() lists in no particular order: here every child before its parent.
        val listed = arrayOf(process(13, parentPid = 11), process(12, parentPid = 1000), process(11, parentPid = 1000))

        assertEquals(listOf(11L to 1000L, 13L to 11L, 12L to 1000L), live(*listed))
    }

    @Test
    fun `a process whose parent is not listed gets Thoreau as its parent`() {
        val listed = arrayOf(process(21, parentPid = 20), process(22, parentPid = null), process(23, parentPid = 21))

        assertEquals(listOf(21L to 1000L, 23L to 21L, 22L to 1000L), live(*listed))
    }

    @Test
    fun `helpers and their descendants are left out`() {
        val listed =
            arrayOf(process(31), process(32), process(33, parentPid = 32), process(34, parentPid = 33), process(35))

        assertEquals(listOf(31L to 1000L, 35L to 1000L), live(*listed, helpers = setOf(32)))
    }

    @Test
    fun `cpu percent is the cpu time since the previous reading over the elapsed time, of one core`() {
        val times = CpuTimes()
        val first = times.next(listOf(process(41, cpuTime = 3.seconds)), START)
        assertNull(first.elapsed)
        assertNull(first.percentOf(ProcessKey(41, START)))

        val second = times.next(listOf(process(41, cpuTime = 6.seconds)), START.plusMillis(1500))

        assertEquals(1500.milliseconds, second.elapsed)
        assertEquals(mapOf(ProcessKey(41, START) to 3.seconds), second.deltas)
        assertEquals(200.0, second.percentOf(ProcessKey(41, START)))
    }

    @Test
    fun `a pid seen again with another start, or seen for the first time, has no cpu percent`() {
        val times = CpuTimes()
        times.next(listOf(process(51, cpuTime = 3.seconds), process(53, cpuTime = 1.seconds)), START)
        val later = START.plusSeconds(1)

        val reading =
            times.next(
                listOf(process(51, start = later, cpuTime = 4.seconds), process(52), process(53, cpuTime = 2.seconds)),
                START.plusSeconds(2),
            )

        assertEquals(mapOf(ProcessKey(53, START) to 1.seconds), reading.deltas)
        assertNull(reading.percentOf(ProcessKey(51, later)))
        assertNull(reading.percentOf(ProcessKey(52, START)))
    }

    @Test
    fun `a process without a cpu time breaks its chain until it reports one twice`() {
        val times = CpuTimes()
        times.next(listOf(process(61, cpuTime = 1.seconds)), START)
        times.next(listOf(process(61, cpuTime = null)), START.plusSeconds(2))

        val third = times.next(listOf(process(61, cpuTime = 2.seconds)), START.plusSeconds(4))
        val fourth = times.next(listOf(process(61, cpuTime = 3.seconds)), START.plusSeconds(6))

        assertEquals(emptyMap(), third.deltas)
        assertEquals(mapOf(ProcessKey(61, START) to 1.seconds), fourth.deltas)
    }

    @Test
    fun `no time between two readings gives no cpu percent`() {
        val times = CpuTimes()
        times.next(listOf(process(71, cpuTime = 1.seconds)), START)

        val reading = times.next(listOf(process(71, cpuTime = 1.seconds + 5.milliseconds)), START)

        assertEquals(mapOf(ProcessKey(71, START) to 5.milliseconds), reading.deltas)
        assertNull(reading.percentOf(ProcessKey(71, START)))
    }

    @Test
    fun `a reading without an elapsed time has no cpu percent, even with a delta`() {
        val reading = CpuReading(elapsed = null, deltas = mapOf(ProcessKey(81, START) to 1.seconds))

        assertNull(reading.percentOf(ProcessKey(81, START)))
    }

    @Test
    fun `a process the previous reading did not list has started since, with its whole cpu time`() {
        val times = CpuTimes()
        val later = START.plusSeconds(1)
        val first =
            times.next(
                listOf(process(91, cpuTime = 1.seconds), process(92, cpuTime = null), process(94)),
                START,
            )

        val second =
            times.next(
                listOf(
                    process(91, cpuTime = 2.seconds),
                    process(92, cpuTime = 3.seconds),
                    process(93, cpuTime = 4.seconds),
                    process(94, start = later, cpuTime = 5.seconds),
                    process(95, cpuTime = null),
                ),
                START.plusSeconds(2),
            )

        assertEquals(emptyMap(), first.started)
        // 92 was listed before without a cpu time, so it did not start since; 94 is another process with a reused pid.
        assertEquals(mapOf(ProcessKey(93, START) to 4.seconds, ProcessKey(94, later) to 5.seconds), second.started)
    }
}
