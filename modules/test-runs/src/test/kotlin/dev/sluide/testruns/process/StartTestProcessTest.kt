package dev.sluide.testruns.process

import dev.sluide.childprocesses.ChildProcessLabel
import dev.sluide.childprocesses.ChildProcessLabels
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

// The login shell is /bin/sh, as on Linux (dash) and macOS (bash as sh), with a home of its own, so that no startup
// file of the user's runs. The tests skip what else the shell prints (the system's profile, job notices).
internal class StartTestProcessTest {
    @TempDir
    lateinit var dir: Path

    private val pids = mutableListOf<Long>()

    @AfterEach
    fun killLeftovers() = pids.forEach { pid -> ProcessHandle.of(pid).ifPresent { it.destroyForcibly() } }

    private fun start(
        script: String,
        environment: Map<String, String> = emptyMap(),
        grace: Duration = 2.seconds,
        folder: Path = dir,
        findShell: ((Long) -> ProcessHandle?)? = null,
    ): TestProcess {
        val shellEnvironment = System.getenv() + mapOf("SHELL" to "/bin/sh", "HOME" to dir.toString()) + environment
        return if (findShell == null) {
            startTestProcess(script, folder, shellEnvironment, grace)
        } else {
            startTestProcess(script, folder, shellEnvironment, grace, findShell)
        }
    }

    /**
     * The lines of [process]'s output, read on a platform thread of its own (pty4j reads natively); [END] after the last.
     * Cut as the run cuts them ([LineSplitter]): on macOS the terminal echoes the typed end of file as `^D\b\b`.
     */
    private fun lines(process: TestProcess): LinkedBlockingQueue<String> {
        val queue = LinkedBlockingQueue<String>()
        Thread.ofPlatform().daemon().start {
            val splitter = LineSplitter(emit = queue::put)
            process.output.reader(Charsets.UTF_8).use { reader ->
                val chars = CharArray(8192)
                while (true) {
                    val count = reader.read(chars)
                    if (count < 0) break
                    splitter.feed(chars, count)
                }
            }
            splitter.end()
            queue.put(END)
        }
        return queue
    }

    /** Takes lines until one matches [pattern]; its match. */
    private fun await(
        lines: LinkedBlockingQueue<String>,
        pattern: Regex,
    ): MatchResult {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (true) {
            val left = deadline - System.nanoTime()
            val line = lines.poll(left.coerceAtLeast(0), TimeUnit.NANOSECONDS) ?: fail("no line matching $pattern")
            if (line == END) fail("the output ended before a line matching $pattern")
            pattern.matchEntire(line)?.let { return it }
        }
    }

    /** Every line up to the end of the output. */
    private fun rest(lines: LinkedBlockingQueue<String>): List<String> {
        val rest = mutableListOf<String>()
        while (true) {
            val line = lines.poll(20, TimeUnit.SECONDS) ?: fail("the output did not end; so far $rest")
            if (line == END) return rest
            rest += line
        }
    }

    private fun awaitDead(pid: Long) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (ProcessHandle.of(pid).map { it.isAlive }.orElse(false)) {
            if (System.nanoTime() > deadline) fail("process $pid is still alive")
            Thread.sleep(20)
        }
    }

    @Test
    fun `stopping ends the shell's children at once, so that the shell and the output end`() {
        // The grace is longer than the test waits: what ends, ends by the stop itself.
        val process =
            start(
                "echo \"shell $$\"; sleep 30 & echo \"child $!\"; sleep 30 & echo \"child $!\"; wait",
                grace = 60.seconds,
            )
        val lines = lines(process)
        val shell = await(lines, Regex("shell (\\d+)")).groupValues[1].toLong()
        val children = List(2) { await(lines, Regex("child (\\d+)")).groupValues[1].toLong() }
        pids += children + shell

        process.stop()

        rest(lines)
        children.forEach(::awaitDead)
        awaitDead(shell)
    }

    @Test
    fun `stopping ends a command that replaced the shell at once`() {
        val process = start("echo \"pid $$\"; exec sleep 30", grace = 60.seconds)
        val lines = lines(process)
        val pid = await(lines, Regex("pid (\\d+)")).groupValues[1].toLong()
        pids += pid

        process.stop()

        rest(lines)
        awaitDead(pid)
    }

    @Test
    fun `a stopped child gets the grace to end on its own, and what it prints meanwhile still comes`() {
        val process =
            start(
                "sh -c 'trap \"sleep 0.3; echo cleaned; exit 0\" TERM; echo \"child $$\"; while :; do sleep 0.1; done' & wait",
                grace = 10.seconds,
            )
        val lines = lines(process)
        val child = await(lines, Regex("child (\\d+)")).groupValues[1].toLong()
        pids += child

        process.stop()

        await(lines, Regex("cleaned"))
        awaitDead(child)
    }

    @Test
    fun `a shell and a child that ignore the stop are killed after the grace`() {
        val process =
            start(
                // Ignored signals are inherited: the shell and all it starts ignore SIGTERM.
                "trap '' TERM; echo \"shell $$\"; sh -c 'echo \"stubborn $$\"; while :; do sleep 0.1; done' & " +
                    "while :; do sleep 0.1; done",
                grace = 300.milliseconds,
            )
        val lines = lines(process)
        val shell = await(lines, Regex("shell (\\d+)")).groupValues[1].toLong()
        val stubborn = await(lines, Regex("stubborn (\\d+)")).groupValues[1].toLong()
        pids += listOf(stubborn, shell)

        process.stop()

        awaitDead(stubborn)
        awaitDead(shell)
        rest(lines)
    }

    @Test
    fun `the command reads an empty stdin, its stderr comes in order with stdout, and its environment is added`() {
        val process = start("echo out; cat; echo err >&2; echo \"[\$EXTRA]\"", mapOf("EXTRA" to "x y"))

        val rest = rest(lines(process))

        assertEquals(listOf("out", "err", "[x y]"), rest.filter { it in setOf("out", "err") || it.startsWith("[") })
        assertEquals(0, process.waitFor())
    }

    @Test
    fun `the command runs in a wide terminal of its own`() {
        val process = start("[ -t 0 ] && [ -t 1 ] && echo terminal; echo \"size \$(stty size)\"; echo \"TERM \$TERM\"")

        val rest = rest(lines(process))

        assertEquals(
            listOf("terminal", "size $TERMINAL_ROWS $TERMINAL_COLUMNS", "TERM xterm-256color"),
            rest.filter { it == "terminal" || it.startsWith("size ") || it.startsWith("TERM ") },
        )
    }

    @Test
    fun `the command runs in the folder and gives its exit code`() {
        val process = start("echo \"in \$(pwd)\"; exit 3")

        val rest = rest(lines(process))

        val folder = rest.single { it.startsWith("in ") }.removePrefix("in ")
        assertEquals(dir.toRealPath(), Path.of(folder).toRealPath())
        assertEquals(3, process.waitFor())
    }

    @Test
    fun `a missing folder cannot be started in`() {
        // The pseudo terminal would start the shell elsewhere.
        val error = assertFailsWith<IOException> { start("echo started", folder = dir.resolve("gone")) }

        assertEquals("No folder ${dir.resolve("gone")}", error.message)
    }

    @Test
    fun `the Resource Monitor names the shell Tests, with the folder's name`() {
        val process = start("sleep 30 & echo \"shell $$\"; wait")
        val lines = lines(process)
        val shell = await(lines, Regex("shell (\\d+)")).groupValues[1].toLong()
        pids += shell

        assertEquals("Tests", ChildProcessLabels.labelOf(shell, null)?.label)
        assertEquals(dir.fileName.toString(), ChildProcessLabels.labelOf(shell, null)?.project)
        process.stop()
        rest(lines)
    }

    @Test
    fun `a shell that was not found is neither named nor signalled by its bare process id`() {
        // Not found means it ended: its process id may be another process's by the time of a stop.
        val process = start("echo \"shell $$\"; while :; do sleep 0.1; done", grace = 100.milliseconds) { null }
        val lines = lines(process)
        val shell = await(lines, Regex("shell (\\d+)")).groupValues[1].toLong()
        pids += shell

        assertNull(ChildProcessLabels.labelOf(shell, null))
        process.stop()

        // No signal to wait for: a kill would come 100 ms after the stop.
        Thread.sleep(1000)
        assertTrue(ProcessHandle.of(shell).map { it.isAlive }.orElse(false))
    }

    @Test
    fun `a shell in the root folder has no project name`() {
        val process = start("sleep 30 & echo \"shell $$\"; wait", folder = Path.of("/"))
        val lines = lines(process)
        val shell = await(lines, Regex("shell (\\d+)")).groupValues[1].toLong()
        pids += shell

        assertEquals(ChildProcessLabel("Tests", null), ChildProcessLabels.labelOf(shell, null))
        process.stop()
        rest(lines)
    }

    private companion object {
        const val END = "\u0000end"
    }
}
