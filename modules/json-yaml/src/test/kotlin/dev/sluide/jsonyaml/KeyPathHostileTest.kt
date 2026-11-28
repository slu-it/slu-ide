package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration

class KeyPathHostileTest {
    private val limit = Duration.ofSeconds(20)

    private fun <T> timed(
        limit: Duration,
        block: () -> T,
    ): T = assertTimeoutPreemptively(limit, ThrowingSupplier { block() })

    private fun usedHeap(): Long {
        repeat(3) { System.gc() }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    }

    @Test
    fun `indexes 100000 nested arrays without a stack overflow`() {
        val text = "[".repeat(100_000)
        val index = timed(limit) { checkNotNull(KeyPaths.json(text, JsonDialect.STRICT)) }
        val innermost = index.at(99_999)
        assertEquals(99_999, innermost?.segments?.size)
        // a boolean, so that a failure does not print 99 999 segments
        assertTrue(innermost?.segments?.all { it == PathSegment.Index(0) } == true)
        assertEquals(KeyPathFind.Found(3), index.find("/0/0/0", 0))
        assertEquals(KeyPathFind.NotFound("Not found: /1"), index.find("/0/1", 0))
    }

    @Test
    fun `indexes 100000 nested objects`() {
        val text = "{\"a\":".repeat(100_000)
        val index = timed(limit) { checkNotNull(KeyPaths.json(text, JsonDialect.STRICT)) }
        assertEquals(99_999, index.at(text.length)?.segments?.size)
    }

    @Test
    fun `indexes an 8 MiB array of objects quickly`() {
        val item = "{\"k\":0,\"v\":\"" + "x".repeat(40) + "\"}"
        val text = buildString { while (length < 8 * 1024 * 1024) append(if (isEmpty()) "[" else ",").append(item) }
        val full = "$text]"
        val index =
            timed(Duration.ofSeconds(10)) { checkNotNull(KeyPaths.json(full, JsonDialect.STRICT)) }
        val last = full.lastIndexOf("\"v\"")
        val at = checkNotNull(index.at(last))
        assertEquals(
            listOf<PathSegment>(PathSegment.Index(text.count { it == '{' } - 1), PathSegment.Key("v")),
            at.segments,
        )
    }

    @Test
    fun `indexes a key of 50 million characters`() {
        val key = "a".repeat(50_000_000)
        val text = "{\"$key\":1}"
        val index = timed(limit) { checkNotNull(KeyPaths.json(text, JsonDialect.STRICT)) }
        val at = checkNotNull(index.at(text.length - 2))
        // size and length, so that a failure does not print a key of 50 million characters
        assertEquals(1, at.segments.size)
        assertEquals(key.length, (at.segments[0] as PathSegment.Key).name.length)
    }

    @Test
    fun `indexes a million members`() {
        val text =
            buildString(14_000_000) {
                append('{')
                for (i in 0 until 1_000_000) append(if (i == 0) "" else ",").append("\"k").append(i).append("\":0")
                append('}')
            }
        val before = usedHeap()
        val index = timed(limit) { checkNotNull(KeyPaths.json(text, JsonDialect.STRICT)) }
        val after = usedHeap()
        // the table is 6 ints per node (24 bytes, up to 48 with the spare capacity); boxed ints would be far above 64
        assertTrue((after - before) / 1_000_001 < 64, "${(after - before) / 1_000_001} bytes per node")
        assertEquals(listOf<PathSegment>(PathSegment.Key("k999999")), index.at(text.length - 2)?.segments)
        assertEquals(KeyPathFind.Found(text.lastIndexOf("\"k999999\"")), index.find(".k999999", 0))
    }

    @ParameterizedTest
    @EnumSource(JsonDialect::class)
    fun `stops with one question once the caller cancels`(dialect: JsonDialect) {
        var asked = 0
        val text =
            if (dialect == JsonDialect.LINES) {
                "[1,2,3]\n".repeat(5000)
            } else {
                "[" + "0,\n".repeat(5000) + "]"
            }
        val result =
            timed(Duration.ofSeconds(5)) {
                KeyPaths.json(text, dialect) {
                    asked++
                    true
                }
            }
        assertNull(result)
        assertEquals(1, asked)
    }

    @Test
    fun `asks the caller while it skips blank lines`() {
        var asked = 0
        val result =
            KeyPaths.json("\n".repeat(5000), JsonDialect.LINES) {
                asked++
                true
            }
        assertNull(result)
        assertEquals(1, asked)
    }

    @Test
    fun `goes on when the caller says no every 1024 lines`() {
        var asked = 0
        val result =
            KeyPaths.json("\n".repeat(2500), JsonDialect.LINES) {
                asked++
                false
            }
        assertNotNull(result)
        assertEquals(2, asked)
    }

    @Test
    fun `does not ask the caller before the 1024th line`() {
        var asked = 0
        val result =
            KeyPaths.json("\n".repeat(1023), JsonDialect.LINES) {
                asked++
                true
            }
        assertNotNull(result)
        assertEquals(0, asked)
    }

    @Test
    fun `an index of a text nobody cancels is complete`() {
        assertNotNull(KeyPaths.json("[1,2,3]", JsonDialect.STRICT) { false })
    }
}
