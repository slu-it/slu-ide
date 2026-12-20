package dev.sluide.editors.rust

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.sluide.languageservers.SessionAccess
import dev.sluide.rustcommon.SERVER_STATUS
import org.eclipse.lsp4j.Diagnostic
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** One line of a recording in `src/test/resources/rust-analyzer` (`record-lsp.sh`): its [line] number from 1. */
internal class Recorded(
    val line: Int,
    val dir: String,
    val message: JsonObject,
) {
    val method: String? get() = message.get("method")?.asString
    val params: JsonElement? get() = message.get("params")
}

/** The lines of the recording [name] (`roots-only-status`), in order. */
internal fun recording(name: String): List<Recorded> {
    val text =
        checkNotNull(Recorded::class.java.getResourceAsStream("/rust-analyzer/$name.jsonl")) { "no recording $name" }
            .use { it.readAllBytes().toString(Charsets.UTF_8) }
    return text.lines().filter { it.isNotBlank() }.mapIndexed { index, line ->
        val entry = JsonParser.parseString(line).asJsonObject
        Recorded(index + 1, entry.get("dir").asString, entry.getAsJsonObject("msg"))
    }
}

/** The params of every `experimental/serverStatus` rust-analyzer sent in the recording [name], in order. */
internal fun recordedStatuses(name: String): List<JsonElement?> =
    recording(name).filter { it.dir == "out" && it.method == SERVER_STATUS }.map { it.params }

/** The params of a `serverStatus` with [health], [quiescent] and [message], as rust-analyzer writes them. */
internal fun status(
    health: String,
    quiescent: Boolean,
    message: String?,
): JsonElement =
    JsonObject().apply {
        addProperty("health", health)
        addProperty("quiescent", quiescent)
        addProperty("message", message)
    }

/** A [SessionAccess] that records what the extension does. */
internal class RecordingAccess : SessionAccess {
    val configurations = CopyOnWriteArrayList<Any>()
    val restarts = CopyOnWriteArrayList<Unit>()
    val workspaceChanges = CopyOnWriteArrayList<Unit>()

    override fun executeCommand(
        command: String,
        args: List<Any?>,
    ): CompletableFuture<Any?> = CompletableFuture.completedFuture(null)

    override fun request(
        method: String,
        params: Any?,
    ): CompletableFuture<JsonElement?> = CompletableFuture.completedFuture(null)

    override fun notify(
        method: String,
        params: Any?,
    ) {}

    override fun configurationChanged(settings: Any) {
        configurations += settings
    }

    override fun keptDiagnostics(file: Path): List<Diagnostic> = emptyList()

    override fun refreshFolder(folder: Path) {}

    override fun workspaceChanged() {
        workspaceChanges += Unit
    }

    override fun restart() {
        restarts += Unit
    }
}

/** A dispatch that keeps the tasks until the test runs them, as the FX thread would run them later. */
internal class QueuedDispatch : (Runnable) -> Unit {
    private val queued = CopyOnWriteArrayList<Runnable>()

    val size: Int get() = queued.size

    override fun invoke(task: Runnable) {
        queued += task
    }

    /** Runs what was queued, in order. */
    fun runAll() {
        while (queued.isNotEmpty()) queued.removeAt(0).run()
    }
}

/** A file with [text], its folders created. */
internal fun Path.file(text: String = ""): Path {
    parent.createDirectories()
    writeText(text)
    return this
}

/** Waits up to [seconds] for [condition]. */
internal fun awaitCondition(
    what: String,
    seconds: Long = 10,
    condition: () -> Boolean,
) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
    while (!condition()) {
        check(System.nanoTime() < deadline) { "timed out waiting for $what" }
        Thread.sleep(10)
    }
}
