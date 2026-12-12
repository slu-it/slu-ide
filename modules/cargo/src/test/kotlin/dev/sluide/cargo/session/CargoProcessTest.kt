package dev.sluide.cargo.session

import dev.sluide.cargo.model.CargoMetadata
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

// The fake cargo is a POSIX shell script, as on Linux and macOS (CI runs both).
internal class CargoProcessTest : CargoSessionFixture() {
    /** [length] bytes of `x` on stdout, as one command. */
    private fun bytes(length: Int) = "head -c $length /dev/zero | tr '\\0' x"

    private fun recorded(name: String) =
        CargoProcessTest::class.java
            .getResourceAsStream("/dev/sluide/cargo/model/$name")!!
            .use { it.readBytes().toString(Charsets.UTF_8) }

    private fun output(run: MetadataRun) = (run as MetadataRun.Output).json

    @Test
    fun `a process that was stopped before it ran never starts`() {
        script("exit 0")
        val process = process()

        process.stop()

        assertEquals(MetadataRun.Stopped, process.run())
        assertEquals(0, calls())
    }

    @Test
    fun `stopping a running process ends it and its child, though the script outlives its child`() {
        script("echo \$\$ > \"\$N/self.pid\"\nsleep 120 &\necho \$! > \"\$N/child.pid\"\nwhile :; do sleep 0.1; done")
        val process = process(timeout = 20.seconds)
        var result: MetadataRun? = null
        val thread = Thread { result = process.run() }
        thread.start()
        val child = pid("child.pid")

        process.stop()

        thread.join(TimeUnit.SECONDS.toMillis(30))
        val self = pid("self.pid")
        try {
            assertEquals(MetadataRun.Stopped, result)
            awaitDead(child)
            awaitDead(self)
        } finally {
            ProcessHandle.of(self).ifPresent { it.destroyForcibly() }
        }
    }

    @Test
    fun `an interrupted run kills the process and its child and keeps the interrupt`() {
        script("echo \$\$ > \"\$N/self.pid\"\nsleep 120 &\necho \$! > \"\$N/child.pid\"\nwait")
        var result: MetadataRun? = null
        var interrupted = false
        val thread =
            Thread {
                result = process().run()
                interrupted = Thread.currentThread().isInterrupted
            }
        thread.start()
        val child = pid("child.pid")
        val self = pid("self.pid")

        thread.interrupt()

        thread.join(TimeUnit.SECONDS.toMillis(30))
        try {
            assertEquals(MetadataRun.Stopped, result)
            assertTrue(interrupted)
            awaitDead(child)
            awaitDead(self)
        } finally {
            ProcessHandle.of(self).ifPresent { it.destroyForcibly() }
        }
    }

    @Test
    fun `output of exactly 16 MiB is kept, one byte more is refused`() {
        script(bytes(CargoMetadata.MAX_BYTES))
        assertEquals(CargoMetadata.MAX_BYTES, output(process(timeout = 20.seconds).run()).length)

        script(bytes(CargoMetadata.MAX_BYTES + 1))
        val refused = process(timeout = 20.seconds).run() as MetadataRun.Failure
        assertTrue(refused.message.contains("16 MiB"), refused.message)
    }

    @Test
    fun `a lot on stdout and stderr at once is read completely, without a pipe deadlock`() {
        script("${bytes(5_000_000)} &\nhead -c 300000 /dev/zero | tr '\\0' e >&2\nwait")

        assertEquals(5_000_000, output(process(timeout = 20.seconds).run()).length)
    }

    @Test
    fun `of a long stderr the end is kept`() {
        script("yes 'a long line of stderr' | head -n 12000 >&2\necho 'the last line' >&2\nexit 1")

        val failure = process(timeout = 20.seconds).run() as MetadataRun.Failure

        assertEquals("the last line", failure.message.lines().last())
        assertEquals(20, failure.message.lines().size)
    }

    @Test
    fun `a program that cannot start is a failure naming it`() {
        script("exit 0")
        cargo.toFile().setExecutable(false)

        val failure = process().run() as MetadataRun.Failure

        assertTrue(failure.message.startsWith("Could not start cargo: "), failure.message)
        assertTrue(failure.message.contains(cargo.toString()), failure.message)
    }

    @Test
    fun `a process over its time limit is a failure and is killed`() {
        script("sleep 120 &\necho \$! > \"\$N/child.pid\"\nwait")

        val failure = process(timeout = 1.seconds).run()

        assertEquals(
            MetadataRun.Failure("cargo metadata took longer than 1 s"),
            (failure as MetadataRun.Failure).let { it },
        )
        awaitDead(pid("child.pid"))
    }

    @Test
    fun `a child that writes the metadata after cargo ended is still read`() {
        // The child writes once its parent shell is gone, as docs/testing.md "Output held open by a left-behind process".
        script(
            "(while kill -0 \$\$ 2>/dev/null; do sleep 0.01; done; sleep 0.2; " +
                "cat \"\$FIXTURES/ws.json\") 2>/dev/null &\n" +
                "sleep 0.3\nexit 0",
        )

        assertEquals(recorded("ws.json"), output(process(timeout = 20.seconds).run()))
    }

    @Test
    fun `a child that writes the error after cargo failed is still read`() {
        script(
            "(while kill -0 \$\$ 2>/dev/null; do sleep 0.01; done; sleep 0.2; " +
                "cat \"\$FIXTURES/broken.stderr\" >&2) >/dev/null &\n" +
                "sleep 0.3\nexit 101",
        )

        val failure = process(timeout = 20.seconds).run() as MetadataRun.Failure

        assertEquals(recorded("broken.stderr").trimEnd(), failure.message)
    }

    @Test
    fun `stderr over the kept size loses its head but a failure without an excerpt says the exit code`() {
        script("printf 'error: head\\n' >&2\nhead -c 200000 /dev/zero >&2\nexit 1")

        assertEquals(
            MetadataRun.Failure("cargo metadata failed with exit code 1"),
            process(timeout = 20.seconds).run(),
        )
    }

    @Test
    fun `stderr of exactly twice the kept size keeps its head`() {
        script("printf 'error: head\\n' >&2\nhead -c 131060 /dev/zero >&2\nexit 1")

        assertEquals(MetadataRun.Failure("error: head"), process(timeout = 20.seconds).run())
    }

    @Test
    fun `a stderr one byte over twice the kept size keeps its end`() {
        // 65,536 lines of "A\n" and one more "A": 131,073 bytes.
        script("yes A | head -n 65536 >&2\nprintf A >&2\nexit 1")

        val failure = process(timeout = 20.seconds).run() as MetadataRun.Failure

        assertEquals((1..20).joinToString("\n") { "A" }, failure.message)
    }

    @Test
    fun `the reader threads are daemons, so a child holding the pipe cannot keep the JVM up`() {
        script("(sleep 120 & echo \$! > \"\$N/child.pid\")\nsleep 0.3\ncat \"\$FIXTURES/ws.json\"")
        val child = { pid("child.pid") }

        try {
            process(timeout = 20.seconds).run()
            val readers = Thread.getAllStackTraces().keys.filter { it.name == "Cargo output" && it.isAlive }

            assertTrue(readers.isNotEmpty(), "the child's pipe holds a reader open")
            assertTrue(readers.all { it.isDaemon })
        } finally {
            ProcessHandle.of(child()).ifPresent { it.destroyForcibly() }
        }
    }

    @Test
    fun `a normal run leaves no exception on its reader threads`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val failures = CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> failures += error }
        try {
            process(timeout = 20.seconds).run()
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }

        assertEquals(emptyList(), failures)
    }

    @Test
    fun `stopping a script that restarts its child leaves no child behind`() {
        script("while :; do sleep 120 & echo \$! >> \"\$N/pids\"; wait; done")
        val process = process(timeout = 20.seconds)
        val thread = Thread { process.run() }
        thread.start()
        await("the first child") { note("pids").exists() && note("pids").readText().isNotBlank() }

        process.stop()

        thread.join(TimeUnit.SECONDS.toMillis(30))
        // Every sleep the script started, also one it started while it was being killed, is dead.
        val pids =
            note("pids")
                .readText()
                .lines()
                .filter { it.isNotBlank() }
                .map { it.toLong() }
        try {
            pids.forEach { awaitDead(it) }
        } finally {
            pids.forEach { pid -> ProcessHandle.of(pid).ifPresent { it.destroyForcibly() } }
        }
    }
}
