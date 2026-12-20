package dev.sluide.rusttests.editor

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import dev.sluide.languageservers.FakeServer
import dev.sluide.languageservers.LspUris
import dev.sluide.rustcommon.SERVER_STATUS
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.jsonrpc.ResponseErrorException
import org.eclipse.lsp4j.jsonrpc.json.MessageJsonHandler
import org.eclipse.lsp4j.jsonrpc.messages.ResponseError
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * rust-analyzer's answers to `experimental/runnables` as the recording [name] shows them (`src/test/resources/
 * rust-analyzer`, contracts in `contracts.md`), keyed by the `in` messages: a request for a document is answered with
 * the recording's answers to the requests for that document (by its path below the project) sent at the same point,
 * before or after its `didOpen`, after as many `didChange`s of it as this server received and after as many reloads as
 * the test let it [reload] (a `workspace/didChangeWatchedFiles` whose statuses went from not quiescent to quiescent
 * before the request); the k-th request there
 * with the k-th of them, the last one again past them. An error answer fails the request with the recorded error. A
 * point the recording never asked at fails the request too (no recording shows its answer). `${PROJECT}` is
 * [project]. It starts with the capabilities the recording's `initialize` was answered with. Only the runnables'
 * answers are replayed: the spike showed that runnables need no client capability (runnables-capability.jsonl), a
 * file never opened is answered after the load (runnables-early.jsonl L227) but not before (runnables-startup.jsonl
 * L4..L21, "file not found"), and a request right after a `didChange` sees the new text (runnables-early.jsonl
 * L231..L239).
 * In runnables-early.jsonl lib.rs is answered as opened from before the load (L24), then complete (L214); after the
 * first change (3 lines inserted at line 1, L231) at L239 and L241; after the second (a test inserted, L242) at L250.
 * In runnables-startup.jsonl lib.rs is answered before its didOpen with "file not found" (L21), after it complete
 * (L240). In runnables-reload.jsonl main.rs is answered with the binary `demo` before the reload (L223) and while it
 * runs (L237), with `renamed` after it (L396).
 * While [holding], answers wait in [held] until the test [release]s them; a held one knows whether it was cancelled.
 */
internal class ReplayedRunnables(
    name: String,
    private val project: Path,
) : FakeServer() {
    /** An answer the test has not let go yet, to the request [id]. */
    inner class Held(
        private val id: String,
        val future: CompletableFuture<JsonElement?>,
        val answer: JsonElement?,
    ) {
        /** Whether the client sent `$/cancelRequest` for it. */
        val cancelled: Boolean get() = id in cancelledIds
    }

    /** Where a request came: the document below the project, whether it was opened, how many changes came. */
    private data class Point(
        val document: String,
        val opened: Boolean,
        val changes: Int,
        val reloads: Int,
    )

    /** The recorded responses (`result` or `error`) by the point they were asked at, in the order they were asked. */
    private val answers: Map<Point, List<JsonObject>>

    /**
     * The `experimental/serverStatus` params rust-analyzer sent after each `workspace/didChangeWatchedFiles`, up to the
     * first quiescent one after one that was not, with the line of that last one.
     */
    private val reloadStatuses: List<Pair<List<JsonElement?>, Int>>

    /** How many reloads the test let happen ([reload]). */
    private val reloads = AtomicInteger()

    /** How many runnables requests came at each point. */
    private val asked = ConcurrentHashMap<Point, Int>()

    /** The runnables requests received. */
    val requests = AtomicInteger()

    /** The runnables requests answered with a recorded error. */
    val errors = AtomicInteger()

    /** Whether answers wait for [release]. */
    @Volatile
    var holding = false

    /** The answers waiting for [release], oldest first. */
    val held = LinkedBlockingQueue<Held>()

    init {
        val lines = recording(name, project)
        // The capabilities rust-analyzer answered `initialize` with: incremental sync makes the client send didChange.
        val initialize = lines.first { it.dir == "in" && it.method == "initialize" }
        val initialized = lines.first { it.dir == "out" && it.method == null && it.id == initialize.id }
        capabilities =
            MessageJsonHandler(emptyMap()).gson.fromJson(
                initialized.message.getAsJsonObject("result").get("capabilities"),
                ServerCapabilities::class.java,
            )
        reloadStatuses =
            lines.filter { it.dir == "in" && it.method == "workspace/didChangeWatchedFiles" }.map { change ->
                val statuses = lines.filter { it.line > change.line && it.dir == "out" && it.method == SERVER_STATUS }
                val quiet =
                    statuses.first { status ->
                        quiescent(status) && statuses.any { it.line < status.line && !quiescent(it) }
                    }
                statuses.filter { it.line <= quiet.line }.map { it.message.get("params") } to quiet.line
            }
        answers =
            lines
                .filter { it.dir == "in" && it.method == RUNNABLES_METHOD }
                .groupBy({ request ->
                    val document = documentOf(request.message.get("params"))

                    fun before(method: String) =
                        lines.count {
                            it.line < request.line &&
                                it.dir == "in" &&
                                it.method == method &&
                                documentOf(it.message.get("params")) == document
                        }
                    Point(
                        document,
                        before("textDocument/didOpen") > 0,
                        before("textDocument/didChange"),
                        reloadStatuses.count { (_, quiet) -> quiet < request.line },
                    )
                }) { request ->
                    lines.first { it.dir == "out" && it.method == null && it.id == request.id }.message
                }
        customAnswer = { method, params ->
            if (method == RUNNABLES_METHOD) answer(params) else CompletableFuture.completedFuture(null)
        }
    }

    /** Sends the statuses of the recording's next reload, from not quiescent to quiescent. */
    fun reload() {
        val (statuses, _) = reloadStatuses[reloads.getAndIncrement()]
        statuses.forEach { clientEndpoint.notify(SERVER_STATUS, it) }
    }

    /** Completes the oldest held answer, waiting up to 10 s for one; the held answer. */
    fun release(): Held {
        val next = checkNotNull(held.poll(10, TimeUnit.SECONDS)) { "no runnables request was held" }
        next.future.complete(next.answer)
        return next
    }

    private fun answer(params: Any?): CompletableFuture<JsonElement?> {
        requests.incrementAndGet()
        val document = documentOf(params as? JsonElement)
        val key =
            Point(
                document,
                documentNotifications.any {
                    it is DidOpenTextDocumentParams && pathOf(
                        it.textDocument.uri,
                    ) == document
                },
                documentNotifications.count {
                    it is DidChangeTextDocumentParams && pathOf(it.textDocument.uri) == document
                },
                reloads.get(),
            )
        val recorded =
            answers[key]
                ?: return CompletableFuture.failedFuture(IllegalStateException("no recorded runnables at $key"))
        val count = asked.merge(key, 1, Int::plus) ?: 1
        val response = recorded[minOf(count, recorded.size) - 1]
        response.getAsJsonObject("error")?.let { error ->
            errors.incrementAndGet()
            val recordedError = ResponseError(error.get("code").asInt, error.get("message").asString, null)
            return CompletableFuture.failedFuture(ResponseErrorException(recordedError))
        }
        val answer = response.get("result")
        if (!holding) return CompletableFuture.completedFuture(answer)
        // Recorded as it arrived, before lsp4j called this: the last runnables request is this one.
        val id = requestIds.last { it.first == RUNNABLES_METHOD }.second
        return CompletableFuture<JsonElement?>().also { held += Held(id, it, answer) }
    }

    private fun quiescent(status: Recorded) =
        status.message
            .getAsJsonObject("params")
            .get("quiescent")
            .asBoolean

    /** The path below the project of the document a request or notification names. */
    private fun documentOf(params: JsonElement?): String =
        pathOf(((params as? JsonObject)?.getAsJsonObject("textDocument")?.get("uri"))?.asString.orEmpty())

    private fun pathOf(uri: String): String {
        val file = LspUris.toPath(uri) ?: return uri
        return project.relativize(file).toString()
    }
}

/** The text of [document] (a path below the project) as the recording [name] opened it. */
internal fun openedText(
    name: String,
    document: String,
): String =
    recording(name)
        .first {
            it.dir == "in" &&
                it.method == "textDocument/didOpen" &&
                it.message
                    .getAsJsonObject("params")
                    .getAsJsonObject("textDocument")
                    .get("uri")
                    .asString
                    .endsWith("/$document")
        }.message
        .getAsJsonObject("params")
        .getAsJsonObject("textDocument")
        .get("text")
        .asString
