package dev.sluide.testruns.process

import com.pty4j.PtyProcess
import com.pty4j.PtyProcessBuilder
import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.childprocesses.ChildProcessLabels
import dev.sluide.loginshell.TERMINAL_TYPE
import dev.sluide.loginshell.loginShellRunning
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** A running test command; tests put a fake in its place. */
internal interface TestProcess {
    /** What the command prints, stdout and stderr merged in order. */
    val output: InputStream

    /** Blocks until the command ended; its exit code. */
    fun waitFor(): Int

    /** Ends the command and everything it started. */
    fun stop()
}

/** The size of the command's terminal: wide, so that no output is cut or wrapped to fit. */
internal const val TERMINAL_COLUMNS = 1000
internal const val TERMINAL_ROWS = 50

/** How long a stopped command and what it started get to end before they are killed. */
internal val STOP_GRACE = 2.seconds

/**
 * Starts [commandLine] in the user's interactive login shell ([environment]'s `SHELL`, ADR 0087) in [folder] with
 * [environment], in a pseudo terminal of its own (ADR 0217): the shell leads a new session and never touches the
 * terminal Thoreau was started from. The first read of its stdin gets an end of file; stderr comes merged into stdout.
 * Labelled "Tests" for the Resource Monitor, once [findShell] found the shell. A stop kills what is left after [grace].
 *
 * @throws IOException if [folder] is no folder or the shell cannot be started
 */
internal fun startTestProcess(
    commandLine: String,
    folder: Path,
    environment: Map<String, String>,
    grace: Duration = STOP_GRACE,
    findShell: (pid: Long) -> ProcessHandle? = { ProcessHandle.of(it).orElse(null) },
): TestProcess {
    // pty4j would start the shell in another folder.
    if (!folder.isDirectory()) throw IOException("No folder $folder")
    val process =
        PtyProcessBuilder(loginShellRunning(commandLine, environment).toTypedArray())
            .setEnvironment(environment + ("TERM" to TERMINAL_TYPE))
            .setDirectory(folder.toString())
            .setInitialColumns(TERMINAL_COLUMNS)
            .setInitialRows(TERMINAL_ROWS)
            .setRedirectErrorStream(true)
            .start()
    // An end of file, as typed in a terminal: a test that reads stdin ends instead of waiting. Closing stdin would
    // close the whole pseudo terminal.
    // pty4j writes unbuffered.
    process.outputStream.write(END_OF_FILE)
    // Not found when the shell already ended and was reaped.
    val shell = findShell(process.pid())
    shell?.let { ChildProcessLabels.register(it, "Tests", folder.fileName?.toString()) }
    return PtyTestProcess(process, shell, grace)
}

/** Ctrl-D, a terminal's end of file. */
private const val END_OF_FILE = 4

/** A test command running in the user's login shell; [shell] is `null` when it ended before it could be found. */
private class PtyTestProcess(
    private val process: PtyProcess,
    private val shell: ProcessHandle?,
    private val grace: Duration,
) : TestProcess {
    override val output: InputStream get() = process.inputStream

    override fun waitFor() = process.waitFor()

    /**
     * Lists what the shell started first (once the shell is gone they are no longer its descendants, and destroying
     * only the shell leaves cargo running, ADR 0217), asks the shell and them to end, and kills what is left after the
     * [grace]. Every signal goes through a [ProcessHandle], which checks the process's start time, never by a bare
     * process id that another process may have by then; a shell that was not found had ended and gets none.
     */
    override fun stop() {
        val shell = shell ?: return
        val started = shell.descendants().toList()
        shell.destroy()
        started.forEach { it.destroy() }
        NamedThreads.virtual("Test run stop") {
            Thread.sleep(grace.inWholeMilliseconds)
            // An interactive shell ignores SIGTERM and may have started more since.
            (started + shell.descendants().toList()).forEach { it.destroyForcibly() }
            shell.destroyForcibly()
        }
    }
}
