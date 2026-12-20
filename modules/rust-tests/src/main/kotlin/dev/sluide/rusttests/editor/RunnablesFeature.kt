package dev.sluide.rusttests.editor

import com.google.gson.JsonElement
import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.DocumentBinding
import dev.sluide.languageservers.ServerState
import dev.sluide.rustcommon.RUST_ANALYZER_ID
import dev.sluide.rustcommon.SERVER_STATUS
import javafx.animation.PauseTransition
import javafx.beans.value.ObservableValue
import kotlin.time.Duration

/** rust-analyzer's request for the runnables of a document (ADR 0217). */
internal const val RUNNABLES_METHOD = "experimental/runnables"

/** What [attachRunnables] uses of a binding; [RunnablesFeature] makes it of a `DocumentBinding`, tests fake it. */
internal interface RunnablesHost {
    /** Whether the server sees the document (`DocumentBinding.served`). */
    val served: ObservableValue<Boolean>

    /** The state of the server (`LanguageServerSession.state`). */
    val state: ObservableValue<ServerState>

    /**
     * Calls [listener] each time a server was initialized and the open documents reached it again
     * (`LanguageServerSession.onConnected`), until the handle is closed.
     */
    fun onConnected(listener: () -> Unit): AutoCloseable

    /**
     * Calls [listener] each time the server becomes quiescent: its `experimental/serverStatus` says quiescent after one
     * that did not or as the first one heard ([quiescentTransitions]), until the handle is closed.
     */
    fun onQuiescent(listener: () -> Unit): AutoCloseable

    /** Asks the server for the document's runnables, [failed] for an error answer; closing the handle cancels it. */
    fun ask(
        answer: (JsonElement?) -> Unit,
        failed: (Throwable) -> Unit,
    ): AutoCloseable

    /** Logs [error], the first error answer for the document. */
    fun logError(error: Throwable)

    /** Calls [listener] after each change of the editor's text until the handle is closed. */
    fun onTextChange(listener: () -> Unit): AutoCloseable
}

/**
 * Keeps [shown] filled with the runnables of [host]'s document while the server serves it and runs ([DocumentRunnables]
 * says when to ask); empty while it does not, and once the handle is closed (the binding ended).
 */
internal fun attachRunnables(
    host: RunnablesHost,
    shown: EditorRunnables,
    schedule: (Duration, () -> Unit) -> AutoCloseable,
): AutoCloseable {
    // One line per binding: a server that keeps failing is asked again every 16 s.
    var errorLogged = false
    val runnables =
        DocumentRunnables(
            { answer, failed ->
                host.ask(answer) { error ->
                    if (!errorLogged) {
                        errorLogged = true
                        host.logError(error)
                    }
                    failed()
                }
            },
            schedule,
            shown::show,
        )

    // Whether the server runs with the documents open on it: already running, or once it announced its connection, until
    // it is no longer Running. The session tells its state listeners Running before it opens the documents on the new
    // server again, and a request sent then reaches rust-analyzer before the file's didOpen: "file not found"
    // (runnables-startup.jsonl L4..L21).
    var connected = host.state.value == ServerState.Running

    fun sync() = runnables.ready(host.served.value == true && connected)

    // Subscribing tells the current value at once: asks now if the document is served on a running server.
    val served = host.served.subscribe { _ -> sync() }
    val state =
        host.state.subscribe { now ->
            if (now != ServerState.Running) connected = false
            sync()
        }
    val connections =
        host.onConnected {
            connected = true
            sync()
        }
    val changes = host.onTextChange(runnables::textChanged)
    val quiescents = host.onQuiescent(runnables::quiescent)
    return AutoCloseable {
        served.unsubscribe()
        state.unsubscribe()
        connections.close()
        changes.close()
        quiescents.close()
        runnables.close()
        shown.show(emptyList())
    }
}

/**
 * The runnables of rust-analyzer's bindings (ADR 0217), added with `CodeIntelligence.addBindingFeature` for
 * [RUST_ANALYZER_ID]: fills the editor's [EditorRunnables] in [editors].
 */
internal class RunnablesFeature(
    private val editors: RustEditors,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable = ::fxDelay,
) : BindingFeature {
    override fun attach(binding: DocumentBinding): AutoCloseable =
        attachRunnables(hostOf(binding), editors.of(binding.editor), schedule)

    private fun hostOf(binding: DocumentBinding) =
        object : RunnablesHost {
            override val served: ObservableValue<Boolean> = binding.served
            override val state: ObservableValue<ServerState> = binding.session.state

            override fun onConnected(listener: () -> Unit) = binding.session.onConnected(listener)

            override fun ask(
                answer: (JsonElement?) -> Unit,
                failed: (Throwable) -> Unit,
            ): AutoCloseable {
                // The document's identifier as it is now: a moved file is asked by its new name.
                val params = mapOf("textDocument" to mapOf("uri" to binding.documentId.uri))
                val request = binding.session.requestJson(RUNNABLES_METHOD, params, answer, failed)
                return AutoCloseable { request.cancel() }
            }

            override fun logError(error: Throwable) {
                log.log(
                    System.Logger.Level.INFO,
                    "rust-analyzer's runnables of ${binding.file} failed, asked again; later errors not logged: $error",
                )
            }

            override fun onQuiescent(listener: () -> Unit) =
                binding.session.onNotification(SERVER_STATUS, quiescentTransitions(listener))

            override fun onTextChange(listener: () -> Unit) = binding.editor.onTextChange { listener() }
        }
}

private val log = System.getLogger(RunnablesFeature::class.java.name)

/** Runs [action] on the FX thread after [delay], unless the handle is closed first. */
internal fun fxDelay(
    delay: Duration,
    action: () -> Unit,
): AutoCloseable {
    val pause = PauseTransition(javafx.util.Duration.millis(delay.inWholeMilliseconds.toDouble()))
    pause.setOnFinished { action() }
    pause.play()
    return AutoCloseable { pause.stop() }
}
