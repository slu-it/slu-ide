package dev.sluide.rusttests.editor

import com.google.gson.JsonElement
import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.DocumentBinding
import dev.sluide.languageservers.ServerState
import javafx.animation.PauseTransition
import javafx.beans.value.ObservableValue
import kotlin.time.Duration

/** rust-analyzer's spec id (rust-editor's `RustAnalyzerSpec.id`; rust-tests does not depend on the type module). */
internal const val RUST_ANALYZER_ID = "rust-analyzer"

/** rust-analyzer's request for the runnables of a document (ADR 0217). */
internal const val RUNNABLES_METHOD = "experimental/runnables"

/** What [attachRunnables] uses of a binding; [RunnablesFeature] makes it of a `DocumentBinding`, tests fake it. */
internal interface RunnablesHost {
    /** Whether the server sees the document (`DocumentBinding.served`). */
    val served: ObservableValue<Boolean>

    /** The state of the server (`LanguageServerSession.state`). */
    val state: ObservableValue<ServerState>

    /** Asks the server for the document's runnables; closing the handle cancels the request. */
    fun ask(answer: (JsonElement?) -> Unit): AutoCloseable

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
    val runnables = DocumentRunnables(host::ask, schedule, shown::show)

    fun sync() = runnables.ready(host.served.value == true && host.state.value == ServerState.Running)

    // Subscribing tells the current value at once: asks now if the document is served on a running server.
    val served = host.served.subscribe { _ -> sync() }
    val state = host.state.subscribe { _ -> sync() }
    val changes = host.onTextChange(runnables::textChanged)
    return AutoCloseable {
        served.unsubscribe()
        state.unsubscribe()
        changes.close()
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

            override fun ask(answer: (JsonElement?) -> Unit): AutoCloseable {
                // The document's identifier as it is now: a moved file is asked by its new name.
                val params = mapOf("textDocument" to mapOf("uri" to binding.documentId.uri))
                val request = binding.session.requestJson(RUNNABLES_METHOD, params, answer)
                return AutoCloseable { request.cancel() }
            }

            override fun onTextChange(listener: () -> Unit) = binding.editor.onTextChange { listener() }
        }
}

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
