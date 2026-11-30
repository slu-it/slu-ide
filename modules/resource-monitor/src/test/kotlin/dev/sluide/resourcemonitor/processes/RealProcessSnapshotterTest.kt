package dev.sluide.resourcemonitor.processes

import org.junit.jupiter.api.AfterEach
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds

class RealProcessSnapshotterTest {
    private val started = mutableListOf<Process>()

    @AfterEach
    fun killLeftovers() {
        for (process in started) process.destroyForcibly()
    }

    private fun awaitTrue(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + 30.seconds.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) fail("timed out waiting until $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `a child process is listed with its pid and executable until it ends`() {
        val snapshotter = ProcessSnapshotter { _, _ -> null }
        val sleep = ProcessBuilder("sleep", "600").start().also { started += it }
        val self = ProcessHandle.current().pid()

        var row: ProcessRow? = null
        awaitTrue("the child is listed") {
            row = snapshotter.snapshot(Instant.now()).find { it.pid == sleep.pid() }
            row != null
        }
        assertEquals(
            Triple(self, "sleep", sleep.info().startInstant().orElse(null)),
            row.let {
                Triple(it?.parentPid, it?.executable, it?.start)
            },
        )

        sleep.destroy()
        awaitTrue("the ended child is no longer listed") {
            snapshotter.snapshot(Instant.now()).none { it.pid == sleep.pid() }
        }
    }
}
