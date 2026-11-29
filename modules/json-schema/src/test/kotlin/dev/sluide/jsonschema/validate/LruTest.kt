package dev.sluide.jsonschema.validate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The cache of compiled schemas: capacity, recency, replacement and several threads. */
class LruTest {
    @Test
    fun `a value put in comes out`() {
        val lru = Lru<Int>(2)

        lru["a"] = 1

        assertEquals(1, lru["a"])
        assertNull(lru["b"])
    }

    @Test
    fun `a put over the capacity pushes out the oldest`() {
        val lru = Lru<Int>(2)

        lru["a"] = 1
        lru["b"] = 2
        lru["c"] = 3

        assertNull(lru["a"])
        assertEquals(2, lru["b"])
        assertEquals(3, lru["c"])
    }

    @Test
    fun `a get makes an entry the newest`() {
        val lru = Lru<Int>(2)
        lru["a"] = 1
        lru["b"] = 2

        assertEquals(1, lru["a"])
        lru["c"] = 3

        assertEquals(1, lru["a"])
        assertNull(lru["b"])
    }

    @Test
    fun `a get of a missing key takes no place`() {
        val lru = Lru<Int>(2)
        lru["a"] = 1
        lru["b"] = 2

        assertNull(lru["x"])
        lru["c"] = 3
        assertEquals(2, lru["b"])
        lru["d"] = 4

        assertNull(lru["c"])
        assertEquals(2, lru["b"])
        assertEquals(4, lru["d"])
    }

    @Test
    fun `a put of a known key replaces the value and makes it the newest, without a push out`() {
        val lru = Lru<Int>(2)
        lru["a"] = 1
        lru["b"] = 2

        lru["a"] = 10
        lru["c"] = 3

        assertEquals(10, lru["a"])
        assertNull(lru["b"])
        assertEquals(3, lru["c"])
    }

    @Test
    fun `exactly the capacity fits`() {
        val lru = Lru<Int>(3)

        lru["a"] = 1
        lru["b"] = 2
        lru["c"] = 3

        assertEquals(listOf(1, 2, 3), listOf(lru["a"], lru["b"], lru["c"]))
    }

    @Test
    fun `values weighing exactly the limit stay, one more pushes out the oldest`() {
        val lru = Lru<Int>(10, maxWeight = 10) { it.toLong() }

        lru["a"] = 5
        lru["b"] = 5
        assertEquals(5, lru["a"])
        assertEquals(5, lru["b"])
        lru["c"] = 1

        assertNull(lru["a"])
        assertEquals(5, lru["b"])
        assertEquals(1, lru["c"])
    }

    @Test
    fun `the newest value stays alone even when it is heavier than the limit`() {
        val lru = Lru<Int>(10, maxWeight = 10) { it.toLong() }
        lru["a"] = 1

        lru["b"] = 50

        assertNull(lru["a"])
        assertEquals(50, lru["b"])
    }

    @Test
    fun `a heavier value pushes out as many old ones as it takes`() {
        val lru = Lru<Int>(10, maxWeight = 10) { it.toLong() }
        lru["a"] = 3
        lru["b"] = 3
        lru["c"] = 3

        lru["d"] = 8

        assertNull(lru["a"])
        assertNull(lru["b"])
        assertNull(lru["c"])
        assertEquals(8, lru["d"])
    }

    @Test
    fun `threads putting and getting keep it consistent`() {
        val lru = Lru<Int>(8)
        val pool = Executors.newFixedThreadPool(8)
        val tasks =
            (0 until 8).map { thread ->
                pool.submit {
                    repeat(5000) { round ->
                        val key = "k${(thread + round) % 20}"
                        lru[key] = round
                        lru[key]
                    }
                }
            }

        tasks.forEach { it.get(60, TimeUnit.SECONDS) }
        pool.shutdown()

        assertEquals(8, (0 until 20).count { lru["k$it"] != null })
    }
}
