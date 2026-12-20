package dev.sluide.rusttests.editor

import com.google.gson.JsonElement
import dev.sluide.rusttests.RustRunnable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** How long after the last change of the text the runnables are asked again. */
internal val CHANGE_DELAY: Duration = 500.milliseconds

/** The waits before asking again after an answer from before the workspace loaded; then the last one, until it loaded. */
internal val RETRY_DELAYS: List<Duration> = listOf(1.seconds, 2.seconds, 4.seconds, 8.seconds, 16.seconds)

/**
 * When the runnables of one served document are asked (ADR 0217): at once when it becomes [ready] (served by a running
 * server, also after a restart), [CHANGE_DELAY] after the last change of the text, at once when the server becomes
 * [quiescent] (an answer while it reloads may hold the workspace before the reload, runnables-reload.jsonl L237), and
 * after an answer from before the workspace loaded or an error answer (`file not found` before the file's `didOpen`)
 * again after each of [RETRY_DELAYS], then every last one of them, while it stays ready (a change, a quiescent server or
 * a new start begins them anew). A change or a quiescent server drops the request still waiting for its answer: it
 * would be for the text or the workspace before. What shows stays until the next answer, by line (a ▶ stays on its line while the user types); no longer
 * ready clears it. A request sent after a change reaches the server after the change: the session sends both in
 * order. FX thread; FX-free, the binding's feature drives it.
 */
internal class DocumentRunnables(
    /**
     * Sends `experimental/runnables` for the document, calling `answer` with the result or `failed` for an error
     * answer; closing the handle cancels it and drops its answer.
     */
    private val ask: (answer: (JsonElement?) -> Unit, failed: () -> Unit) -> AutoCloseable,
    /** Runs an action after a delay unless the handle is closed first. */
    private val schedule: (Duration, () -> Unit) -> AutoCloseable,
    /** The runnables to show now; empty for none. */
    private val show: (List<RustRunnable>) -> Unit,
) : AutoCloseable {
    private var ready = false
    private var request: AutoCloseable? = null

    /** The token of the request whose answer counts; another's is dropped. */
    private var asking: Any? = null
    private var timer: AutoCloseable? = null

    /** How many of [RETRY_DELAYS] were waited since the last change, start or complete answer. */
    private var retries = 0

    /** The server serves the document and runs ([now]) or not. */
    fun ready(now: Boolean) {
        if (now == ready) return
        ready = now
        if (now) {
            retries = 0
            send()
        } else {
            stop()
            show(emptyList())
        }
    }

    /** The editor's text changed. */
    fun textChanged() {
        if (!ready) return
        retries = 0
        drop()
        wait(CHANGE_DELAY)
    }

    /** The server became quiescent (loaded, nothing pending): what it answered while it was not may be outdated. */
    fun quiescent() {
        if (!ready) return
        retries = 0
        stop()
        send()
    }

    override fun close() {
        ready = false
        stop()
    }

    private fun send() {
        // Nothing is pending here: send runs when the document gets ready (after stop), or from the timer that fired,
        // which a change (dropping the request) or an answer started.
        val asked = Any()
        asking = asked

        // A dropped request's answer may still come (a race with the cancel): it is for older text.
        fun current(): Boolean {
            if (asking !== asked) return false
            asking = null
            request = null
            return true
        }
        request =
            ask({ answer ->
                if (!current()) return@ask
                val runnables = runnablesOf(answer)
                if (runnables == null) {
                    retry()
                } else {
                    retries = 0
                    show(runnables)
                }
            }, { if (current()) retry() })
    }

    /** Cancels the request waiting for its answer; its answer is ignored. */
    private fun drop() {
        asking = null
        request?.close()
        request = null
    }

    private fun retry() {
        wait(RETRY_DELAYS[minOf(retries++, RETRY_DELAYS.lastIndex)])
    }

    private fun wait(delay: Duration) {
        timer?.close()
        timer = schedule(delay, ::send)
    }

    private fun stop() {
        timer?.close()
        timer = null
        drop()
    }
}
