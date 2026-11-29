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
    fun `copies of a long scalar end at the character cap, with the note, before the page exists`() {
        val text = "s: &s \"${"x".repeat(20_000)}\"\nl: [${"*s, ".repeat(1999)}*s]\n"

        val page = YamlRenderer.render(text, false, emptySet(), YamlRenderer.MAX_NODES, true)

        assertTrue(page.length < YamlResolve.MAX_CHARS + text.length + 2_000_000, "page of ${page.length} chars")
        assertTrue(page.contains("Showing the first"))
    }

    @Test
    fun `the characters of copied scalars and their notes count, written text does not`() {
        val text = "s: &s ${"x".repeat(10)}\nl: [${"*s, ".repeat(4)}*s]\n"
        val copy = 10 + "from *s".length

        fun copies(chars: Int) =
            (
                (
                    YamlResolve
                        .resolve(
                            parse(text),
                            1000,
                            chars,
                        ).documents
                        .single()
                        .root as YamlMapping
                ).entries[1].value as YamlSequence
            ).items.size

        assertEquals(3, copies(3 * copy))
        assertEquals(2, copies(3 * copy - 1))
        assertTrue(YamlResolve.resolve(parse(text), 1000, 5 * copy).let { !it.truncated })
        assertTrue(YamlResolve.resolve(parse(text), 1000, 5 * copy - 1).truncated)
    }

    @Test
    fun `merged entries count their notes and keys count with the paths that repeat them`() {
        val text = "b: &b {${"k".repeat(100)}: 1}\nd:\n  <<: *b\n"
        val note = "from *b".length

        fun entries(chars: Int) =
            YamlResolve.resolve(parse(text), 1000, chars).let { resolved ->
                ((resolved.documents.single().root as YamlMapping).entries[1].value as YamlMapping).entries.size to
                    resolved.truncated
            }

        // The key as text and once per level of its depth (3, a merge nests one level) in the paths that repeat it, the value, the note.
        val needed = 100 + 100 * 3 + 1 + note
        assertEquals(1 to false, entries(needed))
        assertEquals(true, entries(needed - 1).second)
    }

    @Test
    fun `the cap is no error`() {
        assertNull(YamlResolve.resolve(parse(mergeBomb(5000)), YamlRenderer.MAX_NODES).error)
    }
}
