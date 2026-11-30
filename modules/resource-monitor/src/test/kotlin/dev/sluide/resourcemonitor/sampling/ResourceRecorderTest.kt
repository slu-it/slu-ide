package dev.sluide.resourcemonitor.sampling

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.AfterEach
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class ResourceRecorderTest {
    private val taken = AtomicInteger()
    private val executors = CopyOnWriteArrayList<ScheduledExecutorService>()
    private val recorders = mutableListOf<ResourceRecorder>()

    @AfterEach
    fun stopRecorders() {
        recorders.forEach { it.stop() }
    }

    private fun recorder(
        interval: Duration = 20.milliseconds,
        sample: () -> JvmSample = { sampleAt(T0.plusMillis(taken.incrementAndGet().toLong())) },
    ) = ResourceRecorder(
        interval = interval,
        sample = sample,
        executor = {
            java.util.concurrent.Executors
                .newSingleThreadScheduledExecutor()
                .also { executors += it }
        },
    ).also { recorders += it }

    private fun awaitTrue(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + 30.seconds.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) fail("timed out waiting until $what")
            Thread.sleep(5)
        }
    }

    @Test
    fun `the first sample is taken right away and goes into the history before the listeners hear of it`() {
        val recorder = recorder(interval = 1.hours)
        val heard = CopyOnWriteArrayList<Pair<JvmSample, Int>>()
        recorder.addListener { heard += it to recorder.history.window(100.hours, T0.plusSeconds(1)).size }

        recorder.start()

        awaitTrue("the first sample is heard") { heard.isNotEmpty() }
        assertEquals(listOf(sampleAt(T0.plusMillis(1)) to 1), heard.toList())
    }

    @Test
    fun `samples follow every interval until stop, which ends the schedule`() {
        val recorder = recorder()
        val heard = AtomicInteger()
        recorder.addListener { heard.incrementAndGet() }

        recorder.start()
        awaitTrue("three samples are heard") { heard.get() >= 3 }
        recorder.stop()

        assertTrue(executors.single().awaitTermination(30, TimeUnit.SECONDS), "the executor ends")
        val afterStop = heard.get()
        assertEquals(afterStop, recorder.history.window(100.hours, T0.plusSeconds(100)).size)
        assertEquals(afterStop, taken.get())
    }

    @Test
    fun `start twice starts one schedule, stop twice is harmless, and a stopped recorder starts again`() {
        val recorder = recorder()

        recorder.start()
        recorder.start()
        assertEquals(1, executors.size)
        recorder.stop()
        recorder.stop()
        assertTrue(executors[0].awaitTermination(30, TimeUnit.SECONDS), "the first schedule is stopped")
        val takenBefore = taken.get()
        recorder.start()

        assertEquals(2, executors.size)
        awaitTrue("the restarted recorder samples") { taken.get() > takenBefore }
    }

    @Test
    fun `a closed listener hears no more samples`() {
        val recorder = recorder()
        val closedHeard = AtomicInteger()
        val otherHeard = AtomicInteger()
        val handle = recorder.addListener { closedHeard.incrementAndGet() }
        recorder.addListener { otherHeard.incrementAndGet() }
        assertEquals(2, recorder.listenerCount)
        recorder.start()
        awaitTrue("a sample is heard") { closedHeard.get() >= 1 }

        handle.close()
        assertEquals(1, recorder.listenerCount)
        val atClose = otherHeard.get()
        val closedAtClose = closedHeard.get()
        awaitTrue("two more samples are heard") { otherHeard.get() >= atClose + 2 }

        // At most the sample being delivered while closing reaches the closed listener.
        assertTrue(
            closedHeard.get() <= closedAtClose + 1,
            "closed listener heard ${closedHeard.get() - closedAtClose} more",
        )
    }

    @Test
    fun `a failing listener is logged and neither stops the others nor the recorder`() {
        LogCapture(ResourceRecorder::class.java.name).use { log ->
            val recorder = recorder()
            val heard = AtomicInteger()
            recorder.addListener { throw IllegalStateException("broken listener") }
            recorder.addListener { heard.incrementAndGet() }

            recorder.start()
            awaitTrue("two samples reach the second listener") { heard.get() >= 2 }

            assertTrue(log.lines.any { it.first == Level.WARNING }, "logged: ${log.lines}")
            assertTrue(log.thrown.any { it.message == "broken listener" }, "the listener's error is logged")
        }
    }

    @Test
    fun `a failing sample is logged and the recorder samples on`() {
        LogCapture(ResourceRecorder::class.java.name).use { log ->
            val calls = AtomicInteger()
            val recorder =
                recorder(sample = {
                    if (calls.incrementAndGet() == 1) throw IllegalStateException("no sample")
                    sampleAt(T0)
                })
            val heard = AtomicInteger()
            recorder.addListener { heard.incrementAndGet() }

            recorder.start()
            awaitTrue("a later sample is heard") { heard.get() >= 1 }

            assertTrue(log.thrown.any { it.message == "no sample" }, "logged: ${log.lines}")
        }
    }

    @Test
    fun `the real recorder samples this JVM on its named thread`() {
        val recorder = ResourceRecorder(interval = 1.hours).also { recorders += it }
        val heard = CopyOnWriteArrayList<Pair<String, JvmSample>>()
        recorder.addListener { heard += Thread.currentThread().name to it }
        val before = Instant.now()

        recorder.start()

        awaitTrue("the first sample is heard") { heard.isNotEmpty() }
        val (thread, sample) = heard.first()
        assertEquals("sluide-resource-recorder", thread)
        assertTrue(!sample.time.isBefore(before) && sample.threads >= 1, "a sample of now: $sample")
    }
}
