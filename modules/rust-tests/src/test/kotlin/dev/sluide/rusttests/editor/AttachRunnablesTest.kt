package dev.sluide.rusttests.editor

import com.google.gson.JsonElement
import dev.sluide.languageservers.ServerState
import javafx.beans.property.SimpleObjectProperty
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * A binding's runnables follow whether rust-analyzer serves the document and runs: asked once both hold (also after a
 * restart), cleared when either ends and when the binding ends; a change of the text asks again after the pause, a
 * quiescent server at once.
 */
class AttachRunnablesTest {
    private val served = SimpleObjectProperty(false)
    private val state = SimpleObjectProperty<ServerState>(ServerState.Starting)
    private val asked = mutableListOf<(JsonElement?) -> Unit>()
    private val failures = mutableListOf<(Throwable) -> Unit>()
    private val logged = mutableListOf<Throwable>()
    private val connections = mutableListOf<() -> Unit>()
    private val quiescents = mutableListOf<() -> Unit>()
    private var cancels = 0
    private val textListeners = mutableListOf<() -> Unit>()
    private val timers = mutableListOf<() -> Unit>()

    private val host =
        object : RunnablesHost {
            override val served = this@AttachRunnablesTest.served
            override val state = this@AttachRunnablesTest.state

            override fun onConnected(listener: () -> Unit): AutoCloseable {
                connections += listener
                return AutoCloseable { connections -= listener }
            }

            override fun onQuiescent(listener: () -> Unit): AutoCloseable {
                quiescents += listener
                return AutoCloseable { quiescents -= listener }
            }

            override fun ask(
                answer: (JsonElement?) -> Unit,
                failed: (Throwable) -> Unit,
            ): AutoCloseable {
                asked += answer
                failures += failed
                return AutoCloseable { cancels++ }
            }

            override fun logError(error: Throwable) {
                logged += error
            }

            override fun onTextChange(listener: () -> Unit): AutoCloseable {
                textListeners += listener
                return AutoCloseable { textListeners -= listener }
            }
        }

    private val shown = EditorRunnables()
    private val lib = runnablesAnswer("runnables-files", 254)
    private val libRunnables = assertNotNull(runnablesOf(lib))

    /** The server runs, as the session tells it: the state first, then the connection, once its documents opened. */
    private fun started() {
        state.set(ServerState.Running)
        connections.toList().forEach { it() }
    }

    private fun attach() =
        attachRunnables(host, shown) { _, action ->
            timers += action
            AutoCloseable { timers -= action }
        }

    @Test
    fun `asks once the document is served and the server runs with the documents open, and shows the answer`() {
        attach()
        served.set(true)
        assertEquals(0, asked.size, "the server still starts")

        state.set(ServerState.Running)
        assertEquals(0, asked.size, "running, the document not yet open on it again")
        connections.toList().forEach { it() }
        assertEquals(1, asked.size)
        asked.last()(lib)

        assertEquals(libRunnables, shown.runnables)
    }

    @Test
    fun `asks at once when attached to a served document on a running server`() {
        served.set(true)
        state.set(ServerState.Running)

        attach()

        assertEquals(1, asked.size)
    }

    @Test
    fun `a restart clears the runnables and asks again once the new server runs with the document open`() {
        served.set(true)
        state.set(ServerState.Running)
        attach()
        asked.last()(lib)

        state.set(ServerState.Restarting(1))
        assertEquals(emptyList(), shown.runnables)
        state.set(ServerState.Running)
        assertEquals(1, asked.size, "the new server runs, the document not yet open on it")
        connections.toList().forEach { it() }

        assertEquals(2, asked.size)
    }

    @Test
    fun `an error answer asks again, and only the binding's first one is logged`() {
        served.set(true)
        state.set(ServerState.Running)
        attach()
        val first = IllegalStateException("file not found")

        failures.last()(first)
        timers.single()()
        failures.last()(IllegalStateException("file not found again"))

        assertEquals(2, asked.size)
        assertEquals(listOf<Throwable>(first), logged)
    }

    @Test
    fun `a document no longer served shows no runnables`() {
        served.set(true)
        state.set(ServerState.Running)
        attach()
        asked.last()(lib)

        served.set(false)

        assertEquals(emptyList(), shown.runnables)
    }

    @Test
    fun `a change of the text asks again after the pause`() {
        served.set(true)
        state.set(ServerState.Running)
        attach()

        textListeners.toList().forEach { it() }
        assertEquals(1, asked.size)
        timers.single()()

        assertEquals(2, asked.size)
    }

    @Test
    fun `a quiescent server is asked again`() {
        served.set(true)
        state.set(ServerState.Running)
        attach()
        asked.last()(lib)

        quiescents.toList().forEach { it() }

        assertEquals(2, asked.size)
    }

    @Test
    fun `the binding's end clears the runnables, cancels the request and stops listening`() {
        served.set(true)
        state.set(ServerState.Running)
        val handle = attach()
        asked.last()(lib)
        textListeners.toList().forEach { it() }
        timers.single()()

        handle.close()

        assertEquals(emptyList(), shown.runnables)
        assertEquals(1, cancels, "the one still waiting; the first was answered")
        assertEquals(emptyList(), textListeners)
        assertEquals(emptyList(), connections)
        assertEquals(emptyList(), quiescents)
        state.set(ServerState.Restarting(1))
        started()
        assertEquals(2, asked.size, "no longer following the server")
        served.set(false)
        served.set(true)
        assertEquals(2, asked.size, "no longer following the document")
    }
}
