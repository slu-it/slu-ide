package dev.sluide.rusttests.editor

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import dev.sluide.languageservers.FakeServer
import dev.sluide.languageservers.LspUris
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.jsonrpc.json.MessageJsonHandler
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * rust-analyzer's answers to `experimental/runnables` as the recording [name] shows them (`src/test/resources/
 * rust-analyzer`, contracts in `contracts.md`), keyed by the `in` messages: a request for a document is answered with
 * the recording's answers to the requests for that document (by its path below the project) sent after as many
 * `didChange`s of it as this server received, the k-th request at that text with the k-th of them, the last one again
 * past them. A document or a text the recording never asked about fails the request (no recording shows its answer).
 * `${PROJECT}` is [project]. It starts with the capabilities the recording's `initialize` was answered with. Only the
 * runnables' answers are replayed: the spike showed that runnables need no `didOpen` and no
 * client capability (runnables-capability.jsonl; runnables-early.jsonl L227 asks about a file never opened), and a
 * request right after a `didChange` sees the new text (runnables-early.jsonl L231..L239).
 * In runnables-early.jsonl lib.rs is answered as opened from before the load (L24), then complete (L214); after the
 * first change (3 lines inserted at line 1, L231) at L239 and L241; after the second (a test inserted, L242) at L250.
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

    /** The recorded answers by document and by how many changes of it came before, in the order they were asked. */
    private val answers: Map<Pair<String, Int>, List<JsonElement?>>

    /** How many runnables requests came for each document and number of changes. */
    private val asked = ConcurrentHashMap<Pair<String, Int>, Int>()

    /** The runnables requests received. */
    val requests = AtomicInteger()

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
        answers =
            lines
                .filter { it.dir == "in" && it.method == RUNNABLES_METHOD }
                .groupBy({ request ->
                    val document = documentOf(request.message.get("params"))
                    val changes =
                        lines.count {
                            it.line < request.line &&
                                it.dir == "in" &&
                                it.method == "textDocument/didChange" &&
                                documentOf(it.message.get("params")) == document
                        }
                    document to changes
                }) { request ->
                    lines.first { it.dir == "out" && it.method == null && it.id == request.id }.message.get("result")
                }
        customAnswer = { method, params ->
            if (method == RUNNABLES_METHOD) answer(params) else CompletableFuture.completedFuture(null)
        }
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
        val changes =
            documentNotifications.count { it is DidChangeTextDocumentParams && pathOf(it.textDocument.uri) == document }
        val key = document to changes
        val recorded =
            answers[key]
                ?: return CompletableFuture.failedFuture(IllegalStateException("no recorded runnables of $key"))
        val count = asked.merge(key, 1, Int::plus) ?: 1
        val answer = recorded[minOf(count, recorded.size) - 1]
        if (!holding) return CompletableFuture.completedFuture(answer)
        // Recorded as it arrived, before lsp4j called this: the last runnables request is this one.
        val id = requestIds.last { it.first == RUNNABLES_METHOD }.second
        return CompletableFuture<JsonElement?>().also { held += Held(id, it, answer) }
    }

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
