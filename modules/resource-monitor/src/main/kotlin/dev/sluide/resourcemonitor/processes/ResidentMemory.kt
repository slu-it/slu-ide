package dev.sluide.resourcemonitor.processes

import dev.sluide.backgroundtasks.NamedThreads
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The resident set size of processes; never called on the FX thread (it may run `ps`). */
internal fun interface ResidentMemory {
    /** The bytes each of [pids] holds in memory; a pid without an entry is unknown (ended, not readable). */
    fun of(pids: Collection<Long>): Map<Long, Long>
}

/** The reader of the OS named [osName] (`os.name`): `/proc` on Linux, `ps` on macOS, none elsewhere. */
internal fun residentMemoryFor(
    osName: String,
    helpers: HelperPids = helperPids,
): ResidentMemory =
    when {
        osName.startsWith("Linux") -> ProcStatusMemory()
        osName.startsWith("Mac") -> PsMemory(helpers)
        else -> NoResidentMemory
    }

internal object NoResidentMemory : ResidentMemory {
    override fun of(pids: Collection<Long>): Map<Long, Long> = emptyMap()
}

/** Linux: `VmRSS` of `/proc/<pid>/status`. */
internal class ProcStatusMemory(
    private val proc: Path = Path.of("/proc"),
) : ResidentMemory {
    override fun of(pids: Collection<Long>): Map<Long, Long> =
        pids.mapNotNull { pid -> statusOf(pid)?.let(::parseVmRss)?.let { pid to it } }.toMap()

    private fun statusOf(pid: Long): String? =
        try {
            Files.readString(proc.resolve(pid.toString()).resolve("status"))
        } catch (_: IOException) {
            // Ended meanwhile, or not ours to read.
            null
        }
}

/** The bytes of the `VmRSS:` line of a `/proc/<pid>/status` text (in kB there); `null` without one (a zombie). */
internal fun parseVmRss(status: String): Long? {
    val line = status.lineSequence().firstOrNull { it.startsWith("VmRSS:") } ?: return null
    val parts = line.removePrefix("VmRSS:").trim().split(WHITESPACE)
    if (parts.size != 2 || parts[1] != "kB") return null
    return parts[0].toLongOrNull()?.times(1024)
}

private val WHITESPACE = Regex("\\s+")

/** PsMemory runs on Linux and macOS only, which both have it. */
private val NO_INPUT = File("/dev/null")

/**
 * macOS: one `ps -o pid=,rss= -p <pid,pid,...>` for all pids, with stdin closed and [timeout]; nothing on a timeout.
 * The `ps` process is one of the [helpers] while it runs.
 */
internal class PsMemory(
    private val helpers: HelperPids = helperPids,
    private val command: List<String> = listOf("ps"),
    private val timeout: Duration = 2.seconds,
) : ResidentMemory {
    override fun of(pids: Collection<Long>): Map<Long, Long> {
        if (pids.isEmpty()) return emptyMap()
        val process =
            try {
                ProcessBuilder(command + listOf("-o", "pid=,rss=", "-p", pids.joinToString(",")))
                    .redirectInput(ProcessBuilder.Redirect.from(NO_INPUT))
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            } catch (_: IOException) {
                return emptyMap()
            }
        // A snapshot taken between the start and this line still lists ps; it is gone by the next one.
        helpers.add(process.pid())
        try {
            val output = CompletableFuture<String>()
            NamedThreads.virtual("sluide-resource-ps-reader") {
                output.complete(
                    try {
                        process.inputStream.use { String(it.readAllBytes()) }
                    } catch (_: IOException) {
                        // The process was killed on its timeout, which closed the pipe under the read.
                        ""
                    },
                )
            }
            // The output ends when ps does, or when nothing holds it open any more.
            return parsePsRss(output.get(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS))
        } catch (_: TimeoutException) {
            return emptyMap()
        } finally {
            // Ends a ps that outlasted the timeout.
            process.destroyForcibly()
            helpers.remove(process.pid())
        }
    }
}

/**
 * The bytes per pid of the output of `ps -o pid=,rss=`: one line per process still running, the pid and the RSS in
 * KiB, right-aligned with leading spaces; lines that are not two numbers are skipped.
 */
internal fun parsePsRss(output: String): Map<Long, Long> =
    output
        .lineSequence()
        .mapNotNull { line ->
            val parts = line.trim().split(WHITESPACE)
            val pid = parts[0].toLongOrNull()
            val kib = parts.getOrNull(1)?.toLongOrNull()
            if (parts.size == 2 && pid != null && kib != null) pid to kib * 1024 else null
        }.toMap()
