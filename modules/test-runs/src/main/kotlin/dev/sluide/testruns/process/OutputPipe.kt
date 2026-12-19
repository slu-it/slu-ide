package dev.sluide.testruns.process

import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

/**
 * Reads the output of a [process] on a thread of its own and hands it to the JavaFX thread ([dispatch]) in batches:
 * lines that arrive while a batch waits join it, so a run that prints thousands of lines quickly posts few steps. The
 * lines are decoded as UTF-8, without line breaks ([LineSplitter]) and without the terminal's escape sequences
 * ([withoutEscapes]).
 * [onEnded] gets the exit code once the process ended and its output was read to the end, after the last [onLines];
 * when something the process left behind holds the output open, after [drainGrace], and later lines are dropped.
 */
internal class OutputPipe(
    private val process: TestProcess,
    private val dispatch: (Runnable) -> Unit,
    private val startThread: (name: String, task: Runnable) -> Unit,
    private val drainGrace: Duration,
    private val onLines: (List<String>) -> Unit,
    private val onEnded: (exitCode: Int) -> Unit,
) {
    private val lock = Any()

    /** The lines read and not yet handed over; guarded by [lock]. */
    private var pending = ArrayList<String>()

    /** Whether a step that takes [pending] is posted and has not run yet; guarded by [lock]. */
    private var posted = false

    /** Whether [onEnded] was called; JavaFX thread. */
    private var ended = false

    private val read = CountDownLatch(1)

    /** Starts reading and waiting for the end. */
    fun start() {
        startThread("Test run output", Runnable(::read))
        startThread("Test run end", Runnable(::awaitEnd))
    }

    private fun read() {
        val lines = LineSplitter { line -> offer(withoutEscapes(line)) }
        try {
            InputStreamReader(process.output, Charsets.UTF_8).use { reader ->
                val chars = CharArray(8192)
                while (true) {
                    val count = reader.read(chars)
                    if (count < 0) break
                    lines.feed(chars, count)
                }
            }
        } catch (_: IOException) {
            // Stopping the process can close the pipe under the read: what was read is all there is.
        }
        lines.end()
        read.countDown()
    }

    private fun offer(line: String) {
        synchronized(lock) {
            pending += line
            if (posted) return
            posted = true
        }
        dispatch(Runnable(::handOver))
    }

    /** JavaFX thread: hands the pending lines over, unless the run has ended. */
    private fun handOver() {
        val lines =
            synchronized(lock) {
                posted = false
                pending.also { pending = ArrayList() }
            }
        // Never empty: a step is posted only with a line, and only this step takes them.
        if (!ended) onLines(lines)
    }

    private fun awaitEnd() {
        val exitCode = process.waitFor()
        // A process the command left behind may hold the output open; the run ends anyway.
        read.await(drainGrace.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        // After the step that hands over the last lines: the reader posted it before it counted down.
        dispatch {
            ended = true
            onEnded(exitCode)
        }
    }
}
