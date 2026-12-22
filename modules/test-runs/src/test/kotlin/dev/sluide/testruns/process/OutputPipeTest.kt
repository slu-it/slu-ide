package dev.sluide.testruns.process

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal class OutputPipeTest {
    private val process = FakeTestProcess()

    /** The steps posted to the JavaFX thread; the test thread runs them. */
    private val fx = LinkedBlockingQueue<Runnable>()
    private val postedCount =
        java.util.concurrent.atomic
            .AtomicInteger()
    private val posted get() = postedCount.get()
    private val threads = CopyOnWriteArrayList<Thread>()
    private val batches = mutableListOf<List<String>>()
    private val calls = mutableListOf<String>()

    // Longer than any wait of the tests: a run that ends only after the grace fails them.
    private fun start(drainGrace: Duration = 60.seconds) =
        OutputPipe(
            process,
            {
                postedCount.incrementAndGet()
                fx.put(it)
            },
            { name, task -> threads += Thread.ofVirtual().name(name).start(task) },
            drainGrace,
            { lines ->
                batches += lines
                calls += lines.map { "line $it" }
            },
            {},
            { exitCode -> calls += "ended $exitCode" },
        ).start()

    /** Runs the posted steps until [condition] holds. */
    private fun runFxUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) fail("timed out; calls so far: $calls")
            fx.poll(50, TimeUnit.MILLISECONDS)?.run()
        }
    }

    private fun ended() = calls.any { it.startsWith("ended") }

    @Test
    fun `lines come in order, without carriage returns and escape sequences, and the end comes last`() {
        start()
        process.print("first\r\n\u001B[32msecond\u001B[0m\r\nthird\nlast")
        process.close()
        process.exit(3)

        runFxUntil(::ended)

        assertEquals(listOf("line first", "line second", "line third", "line last", "ended 3"), calls)
    }

    @Test
    fun `output is decoded as UTF-8, also a character split between two reads`() {
        start()
        val bytes = "grüße\n".toByteArray(Charsets.UTF_8)
        process.print(bytes.copyOfRange(0, 3))
        process.print(bytes.copyOfRange(3, bytes.size))
        process.close()
        process.exit(0)

        runFxUntil(::ended)

        assertEquals(listOf("line grüße", "ended 0"), calls)
    }

    @Test
    fun `lines that arrive while a batch waits join it`() {
        start()
        val lines = (1..2_000).map { "line $it" }
        for (line in lines) process.print("$line\n")
        process.close()
        process.exit(0)
        // Nothing runs on the JavaFX thread until the end is posted, so every line joins the first batch.
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (posted < 2 && System.nanoTime() < deadline) Thread.sleep(10)

        runFxUntil(::ended)

        assertEquals(2, posted)
        assertEquals(listOf(lines), batches)
    }

    @Test
    fun `a batch posted before the end is delivered before it`() {
        start()
        process.print("one\n")
        runFxUntil { batches.isNotEmpty() }
        process.print("two\n")
        process.close()
        process.exit(1)

        runFxUntil(::ended)

        assertEquals(listOf("line one", "line two", "ended 1"), calls)
    }

    @Test
    fun `output held open after the end is read until the grace is over, and later lines are dropped`() {
        start(drainGrace = 300.milliseconds)
        process.print("before\n")
        runFxUntil { batches.isNotEmpty() }
        process.exit(0)

        runFxUntil(::ended)
        process.print("late\n")
        process.close()
        threads.forEach { it.join(10_000) }
        while (true) fx.poll()?.run() ?: break

        assertEquals(listOf("line before", "ended 0"), calls)
    }

    @Test
    fun `a failing read ends the output quietly, with what came before`() {
        start()
        process.print("before\npartial")
        process.fail()
        process.exit(143)

        runFxUntil(::ended)

        assertEquals(listOf("line before", "line partial", "ended 143"), calls)
        assertTrue(threads.all { it.join(java.time.Duration.ofSeconds(10)) })
    }
}
