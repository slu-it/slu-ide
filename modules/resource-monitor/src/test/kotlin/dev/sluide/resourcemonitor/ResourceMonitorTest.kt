package dev.sluide.resourcemonitor

import dev.sluide.resourcemonitor.sampling.ResourceRecorder
import dev.sluide.resourcemonitor.sampling.T0
import dev.sluide.resourcemonitor.sampling.sampleAt
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

class ResourceMonitorTest {
    @Test
    fun `the monitor starts and stops its recorder`() {
        val executors = mutableListOf<ScheduledExecutorService>()
        val recorder =
            ResourceRecorder(
                interval = 1.hours,
                sample = { sampleAt(T0) },
                executor = { Executors.newSingleThreadScheduledExecutor().also { executors += it } },
            )
        val monitor = ResourceMonitor(recorder)

        monitor.startRecorder()
        assertEquals(1, executors.size, "the recorder started")
        monitor.stop()

        assertTrue(executors.single().isShutdown, "the recorder stopped")
    }
}
