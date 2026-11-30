package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.function.ThrowingSupplier
import java.lang.management.ManagementFactory
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Hostile texts for the anchor index and the anchor warnings: linear time, no alias expansion. The time tests assert
 * how the CPU time grows with the text (`docs/testing.md`, "Portability"): the macOS runner took 12 times the
 * sandbox's time for the check, so a fixed limit measured the runner.
 */
class YamlAnchorHostileTest {
    private fun <T> timed(
        limit: Duration,
        block: () -> T,
    ): T = assertTimeoutPreemptively(limit, ThrowingSupplier { block() })

    private val threads = ManagementFactory.getThreadMXBean()

    /** The least CPU time of three runs of [block] on this thread. */
    private fun cpuNanos(block: () -> Unit): Long =
        (1..3).minOf {
            val start = threads.currentThreadCpuTime
            block()
            threads.currentThreadCpuTime - start
        }

    /** [run] on four times the input takes at most eight times the CPU time: linear with room, quadratic is 16. */
    private fun assertLinear(
        quarter: () -> Unit,
        full: () -> Unit,
    ) {
        quarter()
        val quarterNanos = cpuNanos(quarter)
        val fullNanos = cpuNanos(full)
        val ratio = fullNanos.toDouble() / maxOf(quarterNanos, 1)
        assertTrue(ratio <= 8.0, "4x the input took ${"%.1f".format(ratio)}x the time (${fullNanos / 1_000_000} ms)")
    }

    @Test
    fun `5 MiB with 100000 anchors and aliases is indexed in linear time`() {
        val text = big()
        assertTrue(text.length >= 5 * 1024 * 1024)
        val quarter = big(25_000)
        assertLinear({ YamlAnchors.index(quarter) { false } }, { YamlAnchors.index(text) { false } })
        val index = checkNotNull(YamlAnchors.index(text) { false })
        assertEquals(100_000, index.anchors.size)
        assertEquals(100_000, index.aliases.size)
        assertTrue(index.complete)
        assertEquals(99_999, index.aliases.last().anchor)
        assertEquals(1, index.usagesOf(500).size)
    }

    @Test
    fun `5 MiB with 100000 anchors and aliases is checked in linear time`() {
        val text = big()
        val quarter = big(25_000)
        assertLinear({ YamlChecks.check(quarter) }, { YamlChecks.check(text) })
        assertEquals(0, YamlChecks.check(text).size)
    }

    @Test
    fun `100000 anchors that nothing uses are warned about up to the cap in linear time`() {
        val text = "- &x 1\n".repeat(100_000)
        val quarter = "- &x 1\n".repeat(25_000)
        assertLinear({ YamlChecks.check(quarter) }, { YamlChecks.check(text) })
        val findings = YamlChecks.check(text)
        assertEquals(1000, findings.size)
        assertEquals(setOf("unused-anchor", "redefined-anchor"), findings.map { it.code }.toSet())
    }

    @Test
    fun `a lookup of each of 100000 aliases takes time linear in their count`() {
        val quarter = checkNotNull(YamlAnchors.index(big(25_000)) { false })
        val full = checkNotNull(YamlAnchors.index(big()) { false })

        fun lookUpAll(index: YamlAnchorIndex) {
            for (i in index.aliases.indices) {
                index.aliasAt(index.aliases[i].nameStart)
                index.anchorAt(index.anchors[i].nameStart)
            }
        }
        // Lookups by binary search grow by n log n; a scan of every alias per lookup would be quadratic.
        assertLinear({ lookUpAll(quarter) }, { lookUpAll(full) })
        assertEquals(99_999, full.aliasAt(full.aliases.last().nameStart))
    }

    @Test
    fun `an alias bomb is indexed without expanding it`() {
        val text =
            buildString {
                append("a: &a [x, x, x, x, x, x, x, x, x]\n")
                for ((previous, name) in "abcdefghi".zipWithNext()) {
                    append("$name: &$name [${List(9) { "*$previous" }.joinToString(", ")}]\n")
                }
            }
        val index = timed(Duration.ofSeconds(5)) { checkNotNull(YamlAnchors.index(text) { false }) }
        assertEquals(9, index.anchors.size)
        assertEquals(72, index.aliases.size)
        assertEquals(9, index.usagesOf(0).size)
        assertTrue(index.complete)
    }

    @Test
    fun `nesting at the depth limit is indexed and checked`() {
        val limit = YamlChecks.MAX_DEPTH
        val text = "[".repeat(limit - 1) + "&a [*a]" + "]".repeat(limit - 1)
        val index = timed(Duration.ofSeconds(5)) { checkNotNull(YamlAnchors.index(text) { false }) }
        assertTrue(index.complete)
        assertEquals(emptyList(), YamlChecks.check(text))
    }

    @Test
    fun `nesting beyond the depth limit stops both with a syntax finding only`() {
        val limit = YamlChecks.MAX_DEPTH
        val text = "&a " + "[".repeat(limit + 1) + "]".repeat(limit + 1)
        val index = timed(Duration.ofSeconds(5)) { checkNotNull(YamlAnchors.index(text) { false }) }
        assertEquals(false, index.complete)
        assertEquals(listOf("syntax"), YamlChecks.check(text).map { it.code })
    }

    @Test
    fun `a long started alias name is placed in linear time`() {
        val text = "a: &x 1\nb: *" + "n".repeat(2_000_000)
        val index = checkNotNull(YamlAnchors.index(text) { false })
        val quarterText = "a: &x 1\nb: *" + "n".repeat(500_000)
        val quarterIndex = checkNotNull(YamlAnchors.index(quarterText) { false })
        assertLinear(
            { YamlAnchors.aliasPlace(quarterText, quarterText.length, quarterIndex) },
            { YamlAnchors.aliasPlace(text, text.length, index) },
        )
        assertEquals(2_000_000, YamlAnchors.aliasPlace(text, text.length, index)?.prefix?.length)
    }

    /** Built per test, so no test class keeps the large text alive. */
    private fun big(count: Int = 100_000): String =
        buildString {
            for (i in 0 until count) {
                append("a$i: &x$i v\nb$i: *x$i\n#").append("-".repeat(30)).append('\n')
            }
        }
}
