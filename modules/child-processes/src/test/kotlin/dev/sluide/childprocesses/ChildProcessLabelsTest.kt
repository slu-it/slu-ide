package dev.sluide.childprocesses

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.time.Duration
import java.time.Instant
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The registry is one object for the whole app: each test labels its own processes and closes its handles, and none
 * expects the registry to be empty.
 */
class ChildProcessLabelsTest {
    private val processes = mutableListOf<Process>()
    private val handles = mutableListOf<AutoCloseable>()

    @AfterEach
    fun cleanUp() {
        handles.forEach(AutoCloseable::close)
        processes.forEach(Process::destroyForcibly)
    }

    /** A real child process that runs until the test ends it, or [cleanUp] does. */
    private fun running(): ProcessHandle = ProcessBuilder("sleep", "30").start().also(processes::add).toHandle()

    private fun register(
        process: ProcessHandle,
        label: String,
        project: String? = "app",
    ): AutoCloseable = ChildProcessLabels.register(process, label, project).also(handles::add)

    /** The start instant of [this], which the OS reports for our own children on Linux and macOS. */
    private val ProcessHandle.start: Instant
        get() {
            val start = info().startInstant()
            assumeTrue(start.isPresent, "the OS reports no start instant")
            return start.get()
        }

    @Test
    fun `a registered process is found by its pid and start instant`() {
        val process = running()
        register(process, "Terminal 1", "app")

        assertEquals(ChildProcessLabel("Terminal 1", "app"), ChildProcessLabels.labelOf(process.pid(), process.start))
    }

    @Test
    fun `a lookup with another start instant misses, as for a reused pid`() {
        val process = running()
        register(process, "Terminal 1")

        assertNull(ChildProcessLabels.labelOf(process.pid(), process.start.plusMillis(1)))
    }

    @Test
    fun `a lookup without a start instant goes by the pid alone`() {
        val process = running()
        register(process, "Terminal 1", null)

        assertEquals(ChildProcessLabel("Terminal 1", null), ChildProcessLabels.labelOf(process.pid(), null))
    }

    @Test
    fun `a registered process without a start instant is found by its pid alone`() {
        val process = FakeProcess(FAKE_PID, start = null, exit = CompletableFuture())
        register(process, "Kokoro")

        assertEquals(ChildProcessLabel("Kokoro", "app"), ChildProcessLabels.labelOf(FAKE_PID, Instant.EPOCH))
    }

    @Test
    fun `closing the handle removes the label, closing it again changes nothing`() {
        val process = running()
        val handle = register(process, "Terminal 1")

        handle.close()
        handle.close()

        assertNull(ChildProcessLabels.labelOf(process.pid(), process.start))
    }

    @Test
    fun `registering a process again replaces its label, closing the older handle keeps the newer one`() {
        val process = running()
        val older = register(process, "Terminal 1")
        val newer = register(process, "Docker Sandbox 1", "other")

        assertEquals(ChildProcessLabel("Docker Sandbox 1", "other"), ChildProcessLabels.labelOf(process.pid(), null))
        older.close()
        assertEquals(ChildProcessLabel("Docker Sandbox 1", "other"), ChildProcessLabels.labelOf(process.pid(), null))

        newer.close()
        assertNull(ChildProcessLabels.labelOf(process.pid(), null))
    }

    @Test
    fun `the label goes away when the process ends`() {
        val process = running()
        val start = process.start
        register(process, "Terminal 1")
        assertEquals(ChildProcessLabel("Terminal 1", "app"), ChildProcessLabels.labelOf(process.pid(), start))

        processes.single().destroy()
        assertTrue(processes.single().waitFor(10, TimeUnit.SECONDS))

        // The registry's onExit callback runs on a JDK thread, maybe after waitFor returned.
        val deadline = System.nanoTime() + 10.seconds.inWholeNanoseconds
        while (ChildProcessLabels.labelOf(process.pid(), start) != null && System.nanoTime() < deadline) {
            Thread.sleep(20)
        }
        assertNull(ChildProcessLabels.labelOf(process.pid(), start))
    }

    @Test
    fun `a process that ended before it was registered gets no label`() {
        val ended = FakeProcess(FAKE_PID + 1, start = Instant.EPOCH, exit = CompletableFuture())
        ended.exit.complete(ended)

        register(ended, "Terminal 1")

        assertNull(ChildProcessLabels.labelOf(FAKE_PID + 1, Instant.EPOCH))
    }

    /**
     * A process whose start instant and end the test decides; its pid is far above any real one (Linux caps pids at
     * 2^22, macOS at 99999).
     */
    private class FakeProcess(
        private val pid: Long,
        private val start: Instant?,
        val exit: CompletableFuture<ProcessHandle>,
    ) : ProcessHandle {
        override fun pid() = pid

        override fun parent(): Optional<ProcessHandle> = Optional.empty()

        override fun children(): Stream<ProcessHandle> = Stream.empty()

        override fun descendants(): Stream<ProcessHandle> = Stream.empty()

        override fun info(): ProcessHandle.Info =
            object : ProcessHandle.Info {
                override fun command(): Optional<String> = Optional.empty()

                override fun commandLine(): Optional<String> = Optional.empty()

                override fun arguments(): Optional<Array<String>> = Optional.empty()

                override fun startInstant(): Optional<Instant> = Optional.ofNullable(start)

                override fun totalCpuDuration(): Optional<Duration> = Optional.empty()

                override fun user(): Optional<String> = Optional.empty()
            }

        override fun onExit(): CompletableFuture<ProcessHandle> = exit

        override fun supportsNormalTermination() = true

        override fun destroy() = false

        override fun destroyForcibly() = false

        override fun isAlive() = !exit.isDone

        override fun compareTo(other: ProcessHandle) = pid.compareTo(other.pid())
    }

    private companion object {
        const val FAKE_PID = 9_000_000_000L
    }
}
