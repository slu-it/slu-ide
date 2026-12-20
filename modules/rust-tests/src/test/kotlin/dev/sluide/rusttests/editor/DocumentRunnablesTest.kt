package dev.sluide.rusttests.editor

import com.google.gson.JsonElement
import dev.sluide.rusttests.RustRunnable
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * When a served document's runnables are asked: on serving, after a change, again after the answer from before the
 * workspace loaded (`runnables-early.jsonl` L24) with a growing wait, and what shows meanwhile.
 */
class DocumentRunnablesTest {
    /** One request: its answer and error callbacks, and whether it was cancelled. */
    private class Request(
        val answer: (JsonElement?) -> Unit,
        val fail: () -> Unit,
    ) {
        var cancelled = false
    }

    /** A delayed action: whether it was cancelled. */
    private class Timer(
        val delay: Duration,
        val action: () -> Unit,
    ) {
        var cancelled = false
    }

    private val requests = mutableListOf<Request>()
    private val timers = mutableListOf<Timer>()
    private val shown = mutableListOf<List<String>>()

    private val runnables =
        DocumentRunnables(
            { answer, failed ->
                val request = Request(answer, failed)
                requests += request
                AutoCloseable { request.cancelled = true }
            },
            { delay, action ->
                val timer = Timer(delay, action)
                timers += timer
                AutoCloseable { timer.cancelled = true }
            },
            { list -> shown += list.map(RustRunnable::name) },
        )

    /** lib.rs after the load (runnables-files L255). */
    private val loaded = runnablesAnswer("runnables-files", 254)

    /** The answer before the workspace loaded (runnables-early L24). */
    private val early = runnablesAnswer("runnables-early", 18)

    private val libNames = namesOf(loaded)

    /** main.rs answered while the server reloaded a changed Cargo.toml, with the binary's old name (runnables-reload L237). */
    private val reloading = runnablesAnswer("runnables-reload", 236)

    /** main.rs after the reload's quiescent status, with the binary's new name (runnables-reload L396). */
    private val reloaded = runnablesAnswer("runnables-reload", 395)

    private fun namesOf(answer: JsonElement) = assertNotNull(runnablesOf(answer)).map(RustRunnable::name)

    /** The timers that are still pending. */
    private fun pending() = timers.filter { !it.cancelled }

    /** Runs the only pending timer; its delay. */
    private fun runTimer(): Duration {
        val timer = assertNotNull(pending().singleOrNull(), "one pending timer, not ${pending().size}")
        timers -= timer
        timer.action()
        return timer.delay
    }

    @Test
    fun `asks once the document is served on a running server and shows the answer`() {
        runnables.ready(false)
        assertEquals(0, requests.size)

        runnables.ready(true)
        assertEquals(1, requests.size)
        requests[0].answer(loaded)

        assertEquals(listOf(libNames), shown)
        runnables.ready(true)
        runnables.ready(true)
        assertEquals(1, requests.size, "still ready: no new request")
    }

    @Test
    fun `a change asks again after the last change's pause, cancelling the timer of the one before`() {
        runnables.ready(true)
        requests[0].answer(loaded)

        runnables.textChanged()
        runnables.textChanged()
        assertEquals(1, requests.size, "not before the pause")
        assertEquals(1, pending().size)
        assertEquals(CHANGE_DELAY, runTimer())

        assertEquals(2, requests.size)
    }

    @Test
    fun `a change while not served asks nothing`() {
        runnables.textChanged()

        assertEquals(emptyList(), pending())
        assertEquals(0, requests.size)
    }

    @Test
    fun `the answer from before the load is asked again after 1, 2, 4, 8 and 16 s, then every 16 s`() {
        runnables.ready(true)
        val waits = mutableListOf<Duration>()
        requests.last().answer(early)
        repeat(8) {
            waits += runTimer()
            requests.last().answer(early)
        }

        assertEquals(listOf(1, 2, 4, 8, 16, 16, 16, 16).map { it.seconds }, waits)
        assertEquals(9, requests.size)
        assertEquals(16.seconds, pending().single().delay, "still asking while the file is served")
        assertEquals(emptyList(), shown, "nothing to show yet")

        runnables.textChanged()
        runTimer()
        requests.last().answer(early)
        assertEquals(1.seconds, pending().single().delay, "a change starts the waits over")
    }

    @Test
    fun `an error answer is asked again after the same waits as one from before the load`() {
        // rust-analyzer answers "file not found" to a request before the file's didOpen (runnables-startup.jsonl L21).
        runnables.ready(true)
        val waits = mutableListOf<Duration>()
        repeat(6) {
            requests.last().fail()
            waits += runTimer()
        }
        requests.last().answer(loaded)

        assertEquals(listOf(1, 2, 4, 8, 16, 16).map { it.seconds }, waits)
        assertEquals(listOf(libNames), shown)
    }

    @Test
    fun `the error answer of a request a change dropped keeps the pause`() {
        runnables.ready(true)
        runnables.textChanged()

        requests[0].fail()

        assertEquals(CHANGE_DELAY, pending().single().delay)
    }

    @Test
    fun `a change drops the request in flight, so its early answer keeps the pause and its old answer shows nothing`() {
        runnables.ready(true)
        runnables.textChanged()
        requests[0].answer(early)

        assertEquals(listOf(true), requests.map { it.cancelled }, "cancelled, nothing asked yet")
        assertEquals(CHANGE_DELAY, pending().single().delay)

        requests[0].answer(loaded)
        assertEquals(emptyList(), shown, "an answer for the text before the change")
        runTimer()
        requests[1].answer(loaded)
        assertEquals(listOf(libNames), shown)
    }

    @Test
    fun `a complete answer after a retry starts the waits over for the next early one`() {
        runnables.ready(true)
        requests.last().answer(early)
        runTimer()
        requests.last().answer(early)
        runTimer()
        requests.last().answer(loaded)
        assertEquals(listOf(libNames), shown)

        // The server restarts: it answers from before the load again.
        runnables.ready(false)
        runnables.ready(true)
        requests.last().answer(early)
        assertEquals(1.seconds, pending().single().delay)
    }

    @Test
    fun `a change while an early answer waits for its retry asks after the pause, not twice`() {
        runnables.ready(true)
        requests.last().answer(early)
        runnables.textChanged()

        assertEquals(CHANGE_DELAY, pending().single().delay)
    }

    @Test
    fun `a quiescent server is asked again, its answer replaces the one it gave while reloading`() {
        runnables.ready(true)
        requests[0].answer(reloading)

        runnables.quiescent()

        assertEquals(2, requests.size)
        requests[1].answer(reloaded)
        assertEquals(listOf(namesOf(reloading), namesOf(reloaded)), shown)
    }

    @Test
    fun `quiescent while not served asks nothing`() {
        runnables.quiescent()

        assertEquals(0, requests.size)
    }

    @Test
    fun `quiescent drops the request in flight and asks at once, its old answer shows nothing`() {
        runnables.ready(true)

        runnables.quiescent()

        assertEquals(listOf(true, false), requests.map { it.cancelled })
        requests[0].answer(reloading)
        requests[1].answer(reloaded)
        assertEquals(listOf(namesOf(reloaded)), shown)
    }

    @Test
    fun `quiescent cancels the wait for a retry and starts the waits over`() {
        runnables.ready(true)
        requests.last().answer(early)
        runTimer()
        requests.last().answer(early)

        runnables.quiescent()

        assertEquals(emptyList(), pending().map { it.delay }, "the 2 s wait")
        assertEquals(3, requests.size)
        requests.last().answer(early)
        assertEquals(1.seconds, pending().single().delay)
    }

    @Test
    fun `no longer served or running clears what shows and cancels what waits, served again asks again`() {
        runnables.ready(true)
        requests[0].answer(loaded)
        runnables.textChanged()
        runTimer()
        runnables.textChanged()

        runnables.ready(false)
        assertEquals(listOf(libNames, emptyList()), shown)
        assertEquals(emptyList(), pending())
        assertEquals(true, requests.last().cancelled)

        runnables.ready(true)
        assertEquals(3, requests.size)
    }

    @Test
    fun `closing cancels the request and the timers`() {
        runnables.ready(true)
        runnables.textChanged()

        runnables.close()

        assertEquals(listOf(true), requests.map { it.cancelled })
        assertEquals(emptyList(), pending())
    }
}
