package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.function.ThrowingSupplier
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Hostile texts for the anchor index and the anchor warnings: linear time, no alias expansion. */
class YamlAnchorHostileTest {
    private fun <T> timed(
        limit: Duration,
        block: () -> T,
    ): T = assertTimeoutPreemptively(limit, ThrowingSupplier { block() })

    @Test
    fun `5 MiB with 100000 anchors and aliases is indexed in under 2 seconds`() {
        val text = big
        assertTrue(text.length >= 5 * 1024 * 1024)
        val index = timed(Duration.ofSeconds(2)) { checkNotNull(YamlAnchors.index(text) { false }) }
        assertEquals(100_000, index.anchors.size)
        assertEquals(100_000, index.aliases.size)
        assertTrue(index.complete)
        assertEquals(99_999, index.aliases.last().anchor)
        assertEquals(1, index.usagesOf(500).size)
    }

    @Test
    fun `5 MiB with 100000 anchors and aliases is checked in under 2 seconds`() {
        val text = big
        val findings = timed(Duration.ofSeconds(2)) { YamlChecks.check(text) }
        assertEquals(0, findings.size)
    }

    @Test
    fun `100000 anchors that nothing uses are warned about up to the cap in under 2 seconds`() {
        val text = "- &x 1\n".repeat(100_000)
        val findings = timed(Duration.ofSeconds(2)) { YamlChecks.check(text) }
        assertEquals(1000, findings.size)
        assertEquals(setOf("unused-anchor", "redefined-anchor"), findings.map { it.code }.toSet())
    }

    @Test
    fun `lookups on 100000 aliases are fast`() {
        val text = big
        val index = checkNotNull(YamlAnchors.index(text) { false })
        timed(Duration.ofSeconds(2)) {
            for (i in 0 until 100_000) {
                index.aliasAt(index.aliases[i].nameStart)
                index.anchorAt(index.anchors[i].nameStart)
            }
        }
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
        val place = timed(Duration.ofSeconds(2)) { YamlAnchors.aliasPlace(text, text.length, index) }
        assertEquals(2_000_000, place?.prefix?.length)
    }

    private companion object {
        /** Built once: the text is large. */
        val big: String =
            buildString {
                for (i in 0 until 100_000) {
                    append("a$i: &x$i v\nb$i: *x$i\n#").append("-".repeat(30)).append('\n')
                }
            }
    }
}
