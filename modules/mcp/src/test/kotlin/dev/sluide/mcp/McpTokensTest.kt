package dev.sluide.mcp

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpTokensTest {
    private val tokens = McpTokens()
    private val first = McpSessionId("first")
    private val second = McpSessionId("second")

    @Test
    fun `a minted token names its session, and no other text does`() {
        val token = tokens.mint(first)

        assertEquals(first, tokens.sessionOf(token))
        assertNull(tokens.sessionOf(token + "x"))
        assertNull(tokens.sessionOf(token.dropLast(1)))
        assertNull(tokens.sessionOf(""))
    }

    @Test
    fun `a token is 256 random bits in URL-safe Base64 without padding`() {
        val minted = (1..20).map { tokens.mint(McpSessionId("s$it")) }

        // 32 bytes are 43 characters of Base64 without padding.
        minted.forEach { assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(it), it) }
        assertEquals(minted.size, minted.toSet().size)
    }

    @Test
    fun `revoking a session ends its token and keeps the others`() {
        val revoked = tokens.mint(first)
        val kept = tokens.mint(second)

        tokens.revoke(first)

        assertNull(tokens.sessionOf(revoked))
        assertEquals(second, tokens.sessionOf(kept))
    }

    @Test
    fun `revoking all ends every token`() {
        val a = tokens.mint(first)
        val b = tokens.mint(second)

        tokens.revokeAll()

        assertNull(tokens.sessionOf(a))
        assertNull(tokens.sessionOf(b))
    }

    @Test
    fun `minting again replaces the session's token`() {
        val old = tokens.mint(first)
        val new = tokens.mint(first)

        assertNotEquals(old, new)
        assertNull(tokens.sessionOf(old))
        assertEquals(first, tokens.sessionOf(new))
    }

    @Test
    fun `a revoked session can get a token again`() {
        tokens.mint(first)
        tokens.revoke(first)

        val token = tokens.mint(first)

        assertEquals(first, tokens.sessionOf(token))
    }

    @Test
    fun `sessions minting, looking up and revoking at the same time each see only their own token`() {
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        try {
            val results =
                (0 until threads).map { thread ->
                    pool.submit(
                        Callable {
                            start.await()
                            (0 until 500).all { round ->
                                val session = McpSessionId("t$thread-$round")
                                val token = tokens.mint(session)
                                val found = tokens.sessionOf(token) == session
                                tokens.revoke(session)
                                found && tokens.sessionOf(token) == null
                            }
                        },
                    )
                }
            start.countDown()

            assertTrue(results.all { it.get(30, TimeUnit.SECONDS) })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `of tokens minted at the same time for one session exactly one stays valid`() {
        repeat(50) {
            val session = McpSessionId("shared-$it")
            val threads = 8
            val pool = Executors.newFixedThreadPool(threads)
            val start = CountDownLatch(1)
            try {
                val minted =
                    (0 until threads).map {
                        pool.submit(
                            Callable {
                                start.await()
                                tokens.mint(session)
                            },
                        )
                    }
                start.countDown()

                val valid = minted.map { it.get(30, TimeUnit.SECONDS) }.filter { tokens.sessionOf(it) == session }
                assertEquals(1, valid.size)
            } finally {
                pool.shutdownNow()
            }
        }
    }

    @Test
    fun `random session ids differ`() {
        val ids = (1..100).map { McpSessionId.random() }

        assertEquals(ids.size, ids.toSet().size)
    }
}
