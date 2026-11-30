package dev.sluide.resourcemonitor.sampling

import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

class SampleHistoryTest {
    private fun Instant.plus(duration: kotlin.time.Duration): Instant = plus(duration.toJavaDuration())

    private fun SampleHistory.all(now: Instant) = window(100.hours, now).map { it.time }

    @Test
    fun `a sample exactly the retention older than the newest is kept, one a millisecond older is dropped`() {
        val retention = 3.hours + 500.milliseconds
        val history = SampleHistory(retention)
        history.add(sampleAt(T0))
        history.add(sampleAt(T0.plus(1.hours)))

        history.add(sampleAt(T0.plus(retention)))
        assertEquals(listOf(T0, T0.plus(1.hours), T0.plus(retention)), history.all(T0.plus(retention)))

        history.add(sampleAt(T0.plus(retention + 1.milliseconds)))
        assertEquals(
            listOf(T0.plus(1.hours), T0.plus(retention), T0.plus(retention + 1.milliseconds)),
            history.all(T0.plus(retention)),
        )
    }

    @Test
    fun `the window holds the samples newer than now minus the span, oldest first`() {
        val history = SampleHistory()
        for (millis in 0..10_000 step 500) history.add(sampleAt(T0.plus(millis.milliseconds)))

        // T0 + 4 s is exactly now - span: not newer, so left out.
        assertEquals(
            (4_500..10_000 step 500).map { T0.plus(it.milliseconds) },
            history.window(6.5.seconds, T0.plus(10.5.seconds)).map { it.time },
        )
    }

    @Test
    fun `a span longer than the history gives every sample`() {
        val history = SampleHistory()
        history.add(sampleAt(T0))
        history.add(sampleAt(T0.plus(2.seconds)))

        assertEquals(listOf(T0, T0.plus(2.seconds)), history.window(10.minutes, T0.plus(2.seconds)).map { it.time })
    }

    @Test
    fun `adding while windows are read loses no sample and never fails`() {
        val history = SampleHistory()
        val count = 20_000
        val pool = Executors.newFixedThreadPool(2)
        val start = CountDownLatch(1)
        try {
            val writer =
                pool.submit {
                    start.await()
                    for (i in 0 until count) history.add(sampleAt(T0.plus(i.milliseconds)))
                }
            val reader =
                pool.submit<Boolean> {
                    start.await()
                    var ordered = true
                    repeat(2_000) {
                        val times = history.window(1.hours, T0.plus(count.milliseconds)).map { it.time }
                        ordered = ordered && times == times.sorted()
                    }
                    ordered
                }
            start.countDown()
            writer.get(60, TimeUnit.SECONDS)
            assertTrue(reader.get(60, TimeUnit.SECONDS), "every window was in order")
        } finally {
            pool.shutdownNow()
        }
        assertEquals(count, history.window(1.hours, T0.plus(count.milliseconds)).size)
    }
}
