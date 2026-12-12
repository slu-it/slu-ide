package dev.sluide.cargo.session

import dev.sluide.cargo.model.CargoMetadata
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration

/** How long the output readers get to finish after the process ended, when something it left behind holds the pipes. */
private const val DRAIN_GRACE_MILLIS = 2_000L

private const val STDERR_KEPT_BYTES = 64 * 1024

/** What running `cargo metadata` came to. */
internal sealed interface MetadataRun {
    class Output(
        val json: String,
    ) : MetadataRun

    data class Failure(
        val message: String,
    ) : MetadataRun

    /** [CargoProcess.stop] ended it. */
    data object Stopped : MetadataRun
}

/**
 * One run of a short CLI process: stdin closed, stdout and stderr drained at once on threads of their own (no pipe
 * deadlock), a time limit, an output cap, and a [stop] that destroys the process and everything it started. The one
 * place of the module that starts a process.
 */
internal class CargoProcess(
    private val command: List<String>,
    private val folder: Path,
    private val environment: Map<String, String?>,
    private val timeout: Duration,
) {
    private val lock = Any()
    private var stopped = false
    private var process: Process? = null

    /**
     * Destroys the process and its descendants, or keeps it from starting; [run] then returns [MetadataRun.Stopped].
     */
    fun stop() {
        val running =
            synchronized(lock) {
                stopped = true
                process
            }
        running?.let(::kill)
    }

    /** Runs to the end; blocks, so never on the FX thread. */
    fun run(): MetadataRun {
        val builder = ProcessBuilder(command).directory(folder.toFile())
        for ((name, value) in environment) {
            if (value == null) builder.environment().remove(name) else builder.environment()[name] = value
        }
        val started =
            synchronized(lock) {
                if (stopped) return MetadataRun.Stopped
                try {
                    builder.start().also { process = it }
                } catch (e: IOException) {
                    return MetadataRun.Failure("Could not start cargo: ${e.message}")
                }
            }
        started.outputStream.close()
        val overflow = AtomicBoolean()
        val out =
            Drain(started.inputStream, CargoMetadata.MAX_BYTES) {
                overflow.set(true)
                kill(started)
            }
        val err = Drain(started.errorStream, STDERR_KEPT_BYTES, keepEnd = true)
        out.start()
        err.start()
        val finished =
            try {
                started.waitFor(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS).also {
                    if (!it) kill(started)
                    out.join(DRAIN_GRACE_MILLIS)
                    err.join(DRAIN_GRACE_MILLIS)
                }
            } catch (e: InterruptedException) {
                // The thread was interrupted (the session closes): nothing may be left running.
                kill(started)
                Thread.currentThread().interrupt()
                return MetadataRun.Stopped
            }
        if (synchronized(lock) { stopped }) return MetadataRun.Stopped
        if (overflow.get()) return MetadataRun.Failure("The output of cargo metadata is over 16 MiB")
        if (!finished) return MetadataRun.Failure("cargo metadata took longer than ${timeout.inWholeSeconds} s")
        val exit = started.exitValue()
        if (exit == 0) return MetadataRun.Output(out.text())
        val excerpt = StderrExcerpt.of(err.text())
        return MetadataRun.Failure(excerpt.ifEmpty { "cargo metadata failed with exit code $exit" })
    }

    /**
     * Lists the descendants, kills the process (so that it starts nothing more, as a script that restarts its child
     * would), then the listed ones.
     */
    private fun kill(process: Process) {
        val tree = process.descendants().toList()
        process.destroyForcibly()
        tree.forEach { it.destroyForcibly() }
    }

    /**
     * Reads [source] on a thread of its own, keeping at most [limit] bytes: the first ones, and [onLimit] once more
     * arrive; or, with [keepEnd], the last ones.
     */
    private class Drain(
        private val source: InputStream,
        private val limit: Int,
        private val keepEnd: Boolean = false,
        private val onLimit: () -> Unit = {},
    ) {
        private val buffer = ByteArrayOutputStream()
        private val thread = Thread(::read, "Cargo output").apply { isDaemon = true }

        fun start() = thread.start()

        fun join(millis: Long) = thread.join(millis)

        @Synchronized
        fun text(): String = buffer.toByteArray().toString(Charsets.UTF_8)

        private fun read() {
            val chunk = ByteArray(8192)
            try {
                source.use {
                    while (true) {
                        val count = it.read(chunk)
                        if (count < 0) return
                        if (!append(chunk, count)) {
                            onLimit()
                            return
                        }
                    }
                }
            } catch (_: IOException) {
                // The process was killed under the reader: what was read is all there is.
            }
        }

        /** Whether the bytes fit; with [keepEnd] they always do. */
        @Synchronized
        private fun append(
            bytes: ByteArray,
            count: Int,
        ): Boolean {
            if (!keepEnd && buffer.size() + count > limit) return false
            buffer.write(bytes, 0, count)
            if (keepEnd && buffer.size() > 2 * limit) {
                val kept = buffer.toByteArray().copyOfRange(buffer.size() - limit, buffer.size())
                buffer.reset()
                buffer.write(kept)
            }
            return true
        }
    }
}
