package dev.sluide.resourcemonitor.processes

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.io.path.createFile
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds

class PsMemoryTest {
    @TempDir
    lateinit var dir: Path

    private val started = mutableListOf<Long>()

    @AfterEach
    fun killLeftovers() {
        for (pid in started) ProcessHandle.of(pid).ifPresent { it.destroyForcibly() }
    }

    /** `sh -c script sh <pid file> <go file>`; ps's own arguments follow as `$3` onwards. */
    private fun standIn(script: String) = listOf("sh", "-c", script, "sh", "$dir/pid", "$dir/go")

    private fun awaitPid(): Long {
        val deadline = System.nanoTime() + 30.seconds.inWholeNanoseconds
        while (!dir.resolve("pid").exists()) {
            if (System.nanoTime() > deadline) fail("the stand-in never wrote its pid")
            Thread.sleep(10)
        }
        return dir
            .resolve("pid")
            .readText()
            .trim()
            .toLong()
            .also { started += it }
    }

    private fun awaitEnd(pid: Long) {
        val deadline = System.nanoTime() + 30.seconds.inWholeNanoseconds
        while (ProcessHandle.of(pid).map { it.isAlive }.orElse(false)) {
            if (System.nanoTime() > deadline) fail("process $pid still runs")
            Thread.sleep(10)
        }
    }

    @Test
    fun `the real ps gives this JVM's memory and nothing for an ended process`() {
        // procps ps on Linux takes macOS's arguments (`-o pid=,rss= -p a,b`) and prints the same format; checked in the
        // sandbox.
        val ended = ProcessBuilder("true").start().apply { waitFor(30, TimeUnit.SECONDS) }.pid()
        val self = ProcessHandle.current().pid()

        val rss = PsMemory().of(listOf(self, ended))

        assertEquals(setOf(self), rss.keys)
        assertTrue(rss.getValue(self) > 1024 * 1024, "a JVM holds more than a MiB, was ${rss[self]}")
    }

    @Test
    fun `ps gets the pids as one argument, and is a helper while it runs`() {
        val helpers = HelperPids()
        val script =
            """echo "${'$'}3 ${'$'}4 ${'$'}5 ${'$'}6" > "${'$'}1.args"; echo ${'$'}${'$'} > "${'$'}1.tmp"; mv "${'$'}1.tmp" "${'$'}1"
            |while [ ! -e "${'$'}2" ]; do sleep 0.01; done; echo "   42   100"
            """.trimMargin()
        val memory = PsMemory(helpers, standIn(script), timeout = 20.seconds)

        val result = CompletableFuture.supplyAsync { memory.of(listOf(5, 6)) }
        val pid = awaitPid()
        assertTrue(pid in helpers, "the running ps is a helper")
        dir.resolve("go").createFile()

        assertEquals(mapOf(42L to 100L * 1024), result.get(30, TimeUnit.SECONDS))
        assertEquals("-o pid=,rss= -p 5,6", dir.resolve("pid.args").readText().trim())
        assertFalse(pid in helpers, "an ended ps is no helper")
    }

    @Test
    fun `ps reads no input`() {
        // With stdin open, cat would wait for input until the timeout and the result would be empty.
        val memory = PsMemory(HelperPids(), standIn("cat > /dev/null; echo '  1  2'"), timeout = 20.seconds)

        assertEquals(mapOf(1L to 2048L), memory.of(listOf(1)))
    }

    @Test
    fun `a ps that outlasts the timeout is killed and gives nothing`() {
        val helpers = HelperPids()
        val script = """echo ${'$'}${'$'} > "${'$'}1.tmp"; mv "${'$'}1.tmp" "${'$'}1"; echo '  1  2'; exec sleep 600"""
        // Long enough for the shell to write its pid on a slow runner (it takes milliseconds), short for the test.
        val memory = PsMemory(helpers, standIn(script), timeout = 1.seconds)

        val result = memory.of(listOf(1))
        val pid = awaitPid()

        assertEquals(emptyMap(), result)
        awaitEnd(pid)
        assertFalse(pid in helpers, "a killed ps is no helper")
    }

    @Test
    fun `output that comes after ps ended is still read`() {
        // The shell waits 0.3 s before it ends, so the reader is reading when it does (docs/testing.md, Portability);
        // its child writes after that.
        val memory = PsMemory(HelperPids(), standIn("(sleep 0.6; echo '  1  2') & sleep 0.3"), timeout = 20.seconds)

        assertEquals(mapOf(1L to 2048L), memory.of(listOf(1)))
    }

    @Test
    fun `output held open past the timeout by a child of ps gives nothing`() {
        val script =
            """sleep 600 & echo ${'$'}! > "${'$'}1.tmp"; mv "${'$'}1.tmp" "${'$'}1"; echo '  1  2'; sleep 0.3"""
        val memory = PsMemory(HelperPids(), standIn(script), timeout = 1.seconds)

        val result = memory.of(listOf(1))
        awaitPid()

        assertEquals(emptyMap(), result)
    }

    @Test
    fun `a ps that cannot start gives nothing`() {
        assertEquals(emptyMap(), PsMemory(HelperPids(), listOf("$dir/no-such-ps")).of(listOf(1)))
    }

    @Test
    fun `no pids start no ps`() {
        val memory = PsMemory(HelperPids(), standIn("echo '  1  2'"))

        assertEquals(emptyMap(), memory.of(emptyList()))
    }
}
