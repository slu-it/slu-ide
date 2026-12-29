package dev.sluide.mcp

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CallLimitTest {
    private var now = 1_000L
    private val limit = CallLimit(max = 3, windowNanos = 100, clock = { now })
    private val session = McpSessionId("s")

    private fun calls(count: Int) = (1..count).map { limit.tryCall(session) }

    @Test
    fun `the calls up to the limit pass and the next one within the window does not`() {
        assertEquals(listOf(true, true, true, false), calls(4))
    }

    @Test
    fun `a call passes again once the oldest counted call left the window`() {
        calls(1)
        now += 50
        calls(2)

        now += 49
        assertFalse(limit.tryCall(session))
        now += 1
        assertTrue(limit.tryCall(session))
        assertFalse(limit.tryCall(session))
    }

    @Test
    fun `refused calls do not count`() {
        calls(3)
        now += 50
        calls(5)

        now += 50
        assertEquals(listOf(true, true, true, false), calls(4))
    }

    @Test
    fun `each session has a limit of its own`() {
        calls(3)

        assertTrue(limit.tryCall(McpSessionId("other")))
    }

    @Test
    fun `sessions whose calls all left the window are not kept`() {
        calls(1)
        now += 100

        limit.tryCall(McpSessionId("other"))

        assertEquals(1, limit.trackedSessions)
    }

    @Test
    fun `with the default clock, the system's, a call passes again once the window has passed`() {
        val real = CallLimit(max = 1, windowNanos = 1_000_000)
        assertTrue(real.tryCall(session))

        val deadline = System.nanoTime() + 5_000_000_000
        while (!real.tryCall(session)) {
            check(System.nanoTime() < deadline) { "the window of 1 ms never passed" }
        }
    }

    @Test
    fun `of calls from many threads at once exactly the limit passes`() {
        val shared = CallLimit(max = 20, clock = { 0 })
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        try {
            val passed =
                (0 until threads).map {
                    pool.submit(
                        Callable {
                            start.await()
                            (0 until 50).count { shared.tryCall(session) }
                        },
                    )
                }
            start.countDown()

            assertEquals(20, passed.sumOf { it.get(30, TimeUnit.SECONDS) })
        } finally {
            pool.shutdownNow()
        }
    }
}
