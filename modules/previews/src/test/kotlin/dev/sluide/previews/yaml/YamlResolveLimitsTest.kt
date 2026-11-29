package dev.sluide.previews.yaml

import kotlin.system.measureTimeMillis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What bounds the resolved view: the node cap, the time it takes and the characters it copies. */
class YamlResolveLimitsTest {
    private fun parse(text: String) = YamlParser.parse(text, YamlRenderer.MAX_NODES)

    private fun count(node: YamlNode?): Int =
        when (node) {
            null -> 0
            is YamlMapping -> 1 + node.entries.sumOf { count(it.key) + count(it.value) }
            is YamlSequence -> 1 + node.items.sumOf { count(it) }
            else -> 1
        }

    private fun scalars(node: YamlNode?): List<String> =
        when (node) {
            is YamlScalar -> listOf(node.value)
            is YamlSequence -> node.items.flatMap { scalars(it) }
            is YamlMapping -> node.entries.flatMap { scalars(it.key) + scalars(it.value) }
            else -> emptyList()
        }

    private fun count(parsed: ParsedYaml) = parsed.documents.sumOf { count(it.root) }

    /** Merges of merges of merges: every level asks the one below it hundreds of times for the same few entries. */
    private fun mergeBomb(widest: Int) =
        "a0: &a0 {k: 1}\n" +
            "a1: &a1 {<<: [${"*a0, ".repeat(299)}*a0]}\n" +
            "a2: &a2 {<<: [${"*a1, ".repeat(149)}*a1]}\n" +
            "a3: &a3 {<<: [${"*a2, ".repeat(widest - 1)}*a2]}\n"

    @Test
    fun `a bomb of merges of merges ends at the cap, fast, with the work it did bounded by it`() {
        val parsed = parse(mergeBomb(50_000))
        lateinit var resolved: ParsedYaml

        val millis = measureTimeMillis { resolved = YamlResolve.resolve(parsed, YamlRenderer.MAX_NODES) }

        assertFalse(parsed.truncated)
        assertTrue(resolved.truncated)
        assertTrue(count(resolved) <= YamlRenderer.MAX_NODES)
        assertTrue(millis < 1000, "took $millis ms")
    }

    @Test
    fun `the cap is no error`() {
        assertNull(YamlResolve.resolve(parse(mergeBomb(5000)), YamlRenderer.MAX_NODES).error)
    }

    @Test
    fun `after an error nothing more is looked at, not even the merges that follow`() {
        val levels = YamlParser.MAX_DEPTH - 5
        val deep = "[".repeat(levels) + "1" + "]".repeat(levels)
        val text =
            "s: &s {k: 1}\na: &a $deep\nb: [[[[[[[[[[*a, xyz]]]]]]]]]]\n<<: [${"*s, ".repeat(1999)}*s]\n"

        val resolved = YamlResolve.resolve(parse(text), 1000)

        assertTrue(resolved.error != null)
        assertFalse(resolved.truncated)
    }

    @Test
    fun `after an error the items of a sequence that follow are not made`() {
        val levels = YamlParser.MAX_DEPTH - 5
        val deep = "[".repeat(levels) + "1" + "]".repeat(levels)
        val resolved = YamlResolve.resolve(parse("a: &a $deep\nb: [[[[[[[[[[*a, xyz]]]]]]]]]]\n"), 100_000)

        assertTrue(resolved.error != null)
        val b = (resolved.documents.single().root as YamlMapping).entries[1].value

        assertFalse(scalars(b).contains("xyz"))
    }

    @Test
    fun `a cut at the look at a merge's alias comes before the depth error of the chain`() {
        val chain =
            (1..2000).joinToString("") { i ->
                if (i == 1) "m1: &m1 {k1: 1}\n" else "m$i: &m$i {<<: *m${i - 1}, k$i: 1}\n"
            }

        // 60100 nodes pay for everything up to the look at the alias of the 200th merge, the one before the depth check.
        val resolved = YamlResolve.resolve(parse(chain), 60_100)

        assertNull(resolved.error)
        assertTrue(resolved.truncated)
    }
}
