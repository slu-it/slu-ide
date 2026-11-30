package dev.sluide.resourcemonitor.processes

import dev.sluide.testsupport.LogCapture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

class ProcessStopperTest {
    private val calls = CopyOnWriteArrayList<String>()

    /**
     * Finds a handle by pid, also an ended one (a process can end between `ProcessHandle.of` and the next call on it);
     * [replaced] answers instead once the grace has begun.
     */
    private fun stopper(
        vararg handles: FakeHandle,
        grace: Duration = 200.milliseconds,
        replaced: Map<Long, FakeHandle> = emptyMap(),
    ): ProcessStopper {
        val all =
            handles
                .flatMap { listOf(it) + it.descendants().toList().filterIsInstance<FakeHandle>() }
                .associateBy { it.pid() }
        return ProcessStopper(grace = grace, pollInterval = 10.milliseconds, find = { pid ->
            val graceBegun = calls.isNotEmpty()
            replaced[pid]?.takeIf { graceBegun } ?: all[pid]
        })
    }

    private fun logged(block: () -> Unit): List<Pair<Level, String>> =
        LogCapture(ProcessStopper::class.java.name).use { log ->
            block()
            log.lines.toList()
        }

    @Test
    fun `the descendants get the signal first, the deepest first, and each end is logged by name and pid`() {
        val grandchild = FakeHandle(3, command = "/usr/bin/sleep", calls = calls)
        val child = FakeHandle(2, command = "/bin/sh", calls = calls, children = listOf(grandchild))
        val root = FakeHandle(1, command = "/usr/bin/zsh", calls = calls, children = listOf(child))

        val lines = logged { stopper(root).stop(1, START) }

        assertEquals(listOf("destroy 3", "destroy 2", "destroy 1"), calls.toList())
        assertEquals(
            listOf(
                Level.INFO to "Stopped sleep (pid 3)",
                Level.INFO to "Stopped sh (pid 2)",
                Level.INFO to "Stopped zsh (pid 1)",
            ),
            lines,
        )
    }

    @Test
    fun `a process still running after the grace is stopped by force, the others are left alone`() {
        val child = FakeHandle(2, command = "/bin/sh", ignoresTerm = true, calls = calls)
        val root = FakeHandle(1, command = "/usr/bin/make", calls = calls, children = listOf(child))

        val lines = logged { stopper(root).stop(1, START) }

        assertEquals(listOf("destroy 2", "destroy 1", "destroyForcibly 2"), calls.toList())
        assertEquals(listOf(Level.INFO to "Stopped sh (pid 2) by force", Level.INFO to "Stopped make (pid 1)"), lines)
    }

    @Test
    fun `every process running at the end of the grace gets the forced kill, one that ended meanwhile is stopped`() {
        val child = FakeHandle(2, ignoresTerm = true, calls = calls)
        val shell =
            FakeHandle(
                1,
                command = "/bin/sh",
                ignoresTerm = true,
                calls = calls,
                children = listOf(child),
                waitsFor = child,
            )

        val lines = logged { stopper(shell).stop(1, START) }

        // The shell ends with its killed child before its own kill comes, which then finds nothing to kill.
        assertEquals(listOf("destroy 2", "destroy 1", "destroyForcibly 2", "destroyForcibly 1"), calls.toList())
        assertEquals(listOf(Level.INFO to "Stopped sleep (pid 2) by force", Level.INFO to "Stopped sh (pid 1)"), lines)
    }

    @Test
    fun `a process that takes a moment to end on the signal is waited for, not killed`() {
        val root = FakeHandle(1, command = "/usr/bin/make", calls = calls, endsAfterChecks = 3)

        val lines = logged { stopper(root, grace = 10.seconds).stop(1, START) }

        assertEquals(listOf("destroy 1"), calls.toList())
        assertEquals(listOf(Level.INFO to "Stopped make (pid 1)"), lines)
    }

    @Test
    fun `a process the kill fails on is logged as not stopped`() {
        val child = FakeHandle(2, ignoresTerm = true, refusesKill = true, calls = calls)
        val root = FakeHandle(1, command = "/usr/bin/make", calls = calls, children = listOf(child))

        val lines = logged { stopper(root).stop(1, START) }

        assertEquals(listOf("destroy 2", "destroy 1", "destroyForcibly 2"), calls.toList())
        assertEquals(listOf(Level.INFO to "Could not stop sleep (pid 2)", Level.INFO to "Stopped make (pid 1)"), lines)
    }

    @Test
    fun `a pid that belongs to a process of another start is not touched`() {
        val other = FakeHandle(1, start = START.plusSeconds(60), calls = calls)

        stopper(other).stop(1, START)

        assertEquals(emptyList(), calls.toList())
    }

    @Test
    fun `an ended process is nothing to stop`() {
        stopper().stop(1, START)

        assertEquals(emptyList(), calls.toList())
    }

    @Test
    fun `a survivor whose pid another process took during the grace is not stopped by force`() {
        val child = FakeHandle(2, ignoresTerm = true, calls = calls)
        val root = FakeHandle(1, calls = calls, children = listOf(child))
        val newcomer = FakeHandle(2, start = START.plusSeconds(60), calls = calls)

        stopper(root, replaced = mapOf(2L to newcomer)).stop(1, START)

        assertEquals(listOf("destroy 2", "destroy 1"), calls.toList())
    }

    @Test
    fun `stop returns once all ended, without waiting out the grace`() {
        val root = FakeHandle(1, calls = calls, children = listOf(FakeHandle(2, calls = calls)))

        val started = System.nanoTime()

        stopper(root, grace = 10.seconds).stop(1, START)

        // Fakes end at once; half the grace is a wide margin for a slow runner and still tells it from a full wait.
        val took = (System.nanoTime() - started).nanoseconds
        assertTrue(took < 5.seconds, "took $took")
        assertEquals(listOf("destroy 2", "destroy 1"), calls.toList())
    }
}
