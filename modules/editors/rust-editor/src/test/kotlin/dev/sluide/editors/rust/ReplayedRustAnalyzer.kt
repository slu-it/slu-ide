package dev.sluide.editors.rust

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.sluide.languageservers.FakeServer
import dev.sluide.rustcommon.SERVER_STATUS
import org.eclipse.lsp4j.DidChangeConfigurationParams
import org.eclipse.lsp4j.DidChangeWatchedFilesParams
import org.eclipse.lsp4j.DidChangeWorkspaceFoldersParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.jsonrpc.json.MessageJsonHandler
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * rust-analyzer as the recording [name] shows it (`src/test/resources/rust-analyzer`, ADR 0178): `initialize` answers
 * the recorded capabilities, and the k-th `initialized`, `didChangeWorkspaceFolders`, `didOpen`, `didSave`,
 * `didChangeWatchedFiles` or `didChangeConfiguration` the client sends is answered by what the server sent after the
 * k-th one of the recording, up to the client's next message: its notifications (`serverStatus`, progress) and its own
 * requests (`workspace/configuration`, `client/registerCapability`), in their order and counts, with `${PROJECT}` as
 * [project]; its status only to a client that declared it. What the client answered to a recorded `workspace/configuration` is kept in [configurationAnswers].
 */
internal class ReplayedRustAnalyzer(
    name: String,
    private val project: Path,
) : FakeServer() {
    private val lines = recording(name)
    private val received = ConcurrentHashMap<String, Int>()

    /** The client's answers to the replayed `workspace/configuration` requests, in order. */
    val configurationAnswers = CopyOnWriteArrayList<Any?>()

    init {
        val answer = lines.first { it.dir == "out" && it.message.has("result") }
        capabilities =
            gson.fromJson(answer.message.getAsJsonObject("result").get("capabilities"), ServerCapabilities::class.java)
    }

    override fun initialized(params: InitializedParams) {
        super.initialized(params)
        replayAfter("initialized")
    }

    override fun didChangeWorkspaceFolders(params: DidChangeWorkspaceFoldersParams) {
        super.didChangeWorkspaceFolders(params)
        replayAfter("workspace/didChangeWorkspaceFolders")
    }

    override fun didOpen(params: DidOpenTextDocumentParams) {
        super.didOpen(params)
        replayAfter("textDocument/didOpen")
    }

    override fun didSave(params: DidSaveTextDocumentParams) {
        super.didSave(params)
        replayAfter("textDocument/didSave")
    }

    override fun didChangeWatchedFiles(params: DidChangeWatchedFilesParams) {
        super.didChangeWatchedFiles(params)
        replayAfter("workspace/didChangeWatchedFiles")
    }

    override fun didChangeConfiguration(params: DidChangeConfigurationParams) {
        super.didChangeConfiguration(params)
        replayAfter("workspace/didChangeConfiguration")
    }

    /**
     * Sends what the server sent after the k-th client message [method] of the recording, k counting this one; nothing
     * for one the recording has not. Never waits for an answer: answers arrive on this server's only reader thread.
     */
    private fun replayAfter(method: String) {
        val count = received.merge(method, 1, Int::plus) ?: 1
        val start = lines.filter { it.dir == "in" && it.method == method }.getOrNull(count - 1) ?: return
        for (line in lines.drop(start.line)) {
            if (line.dir == "in") {
                if (line.method != null) return
                continue
            }
            val sent = line.method ?: continue
            if (sent == SERVER_STATUS && !statusDeclared()) continue
            val params = line.params?.let(::withProject)
            if (line.message.has("id")) {
                val answer = clientEndpoint.request(sent, params)
                if (sent == "workspace/configuration") answer.thenAccept { configurationAnswers += it }
            } else {
                clientEndpoint.notify(sent, params)
            }
        }
    }

    /**
     * Whether the client declared `experimental.serverStatusNotification`: rust-analyzer sends its status only then
     * (no-cargo.jsonl has none, no-cargo-status.jsonl the same case declared, L5, L14, L27).
     */
    private fun statusDeclared(): Boolean =
        (initializeParams?.capabilities?.experimental as? JsonObject)
            ?.get("serverStatusNotification")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
            ?.asBoolean == true

    private fun withProject(params: JsonElement): JsonElement =
        JsonParser.parseString(params.toString().replace("\${PROJECT}", project.toString()))

    private companion object {
        val gson = MessageJsonHandler(emptyMap()).gson
    }
}
