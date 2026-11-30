package dev.sluide.resourcemonitor.processes

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.AfterEach
import java.nio.file.Path
import kotlin.jvm.optionals.getOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RealProcessStopperTest {
    private val handles = mutableListOf<ProcessHandle>()

    @AfterEach
    fun killLeftovers() {
        for (handle in handles) handle.destroyForcibly()
    }

    /** Starts `sh -c script` and returns it once it printed its first line, with its child that line names. */
    private fun startTree(script: String): Pair<Process, ProcessHandle> {
        val shell = ProcessBuilder("sh", "-c", script).redirectErrorStream(true).start()
        handles += shell.toHandle()
        // The line comes after the shell started its child, so the child exists (a slow runner starts late).
        val childPid =
            shell
                .inputReader()
                .readLine()
                ?.trim()
                ?.toLong() ?: fail("the shell printed nothing")
        val child = ProcessHandle.of(childPid).getOrNull() ?: fail("child $childPid is not running")
        handles += child
        // `$!` names the forked job, which may not have exec'd `sleep` yet (docs/testing.md, Portability).
        val deadline = System.nanoTime() + 30.seconds.inWholeNanoseconds
        while (executableName(child) != "sleep") {
            if (System.nanoTime() > deadline) fail("child $childPid never became sleep")
            Thread.sleep(10)
        }
        return shell to child
    }

    private fun executableName(handle: ProcessHandle): String? =
        handle
            .info()
            .command()
            .getOrNull()
            ?.substringAfterLast('/')

    /** The shell's executable: `sh` is a link to `dash` on Debian, and the platform reports the target. */
    private fun nameOf(shell: Process): String =
        Path.of(shell.info().command().getOrNull() ?: fail("no command")).fileName.toString()

    private fun awaitEnd(handle: ProcessHandle) {
        val deadline = System.nanoTime() + 30.seconds.inWholeNanoseconds
        while (handle.isAlive) {
            if (System.nanoTime() > deadline) fail("process ${handle.pid()} still runs")
            Thread.sleep(20)
        }
    }

    @Test
    fun `a shell and its child end on the signal`() {
        val (shell, child) = startTree("sleep 600 & echo \$!; wait")
        val shellName = nameOf(shell)

        val lines =
            LogCapture(ProcessStopper::class.java.name).use { log ->
                ProcessStopper(grace = 30.seconds).stop(shell.pid(), shell.info().startInstant().getOrNull())
                log.messages()
            }

        awaitEnd(child)
        awaitEnd(shell.toHandle())
        assertEquals(
            listOf("Stopped sleep (pid ${child.pid()})", "Stopped $shellName (pid ${shell.pid()})"),
            lines,
        )
    }

    @Test
    fun `a shell that ignores the signal and its child are stopped by force after the grace`() {
        // Checked in the sandbox with `kill -TERM`: this shell survives SIGTERM, and so does its background sleep, which
        // inherits the ignored signal. The sleeps outlast the 30 s waits, so only a kill can end them in time.
        val (shell, child) = startTree("trap '' TERM; sleep 600 & echo \$!; wait")
        val shellName = nameOf(shell)
        val stopper = ProcessStopper(grace = 300.milliseconds)

        val lines =
            LogCapture(ProcessStopper::class.java.name).use { log ->
                stopper.stop(shell.pid(), shell.info().startInstant().getOrNull())
                log.messages()
            }

        awaitEnd(child)
        awaitEnd(shell.toHandle())
        assertFalse(shell.isAlive)
        // The shell may end on its own once its sleep is killed, before its own kill comes.
        val shellLine = "Stopped $shellName (pid ${shell.pid()})"
        assertTrue(shellLine in lines || "$shellLine by force" in lines, "logged: $lines")
        assertTrue("Stopped sleep (pid ${child.pid()}) by force" in lines, "logged: $lines")
    }
}
