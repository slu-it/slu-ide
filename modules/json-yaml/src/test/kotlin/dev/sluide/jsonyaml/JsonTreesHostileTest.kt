package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import java.time.Duration

class JsonTreesHostileTest {
    private fun <T> timed(
        limit: Duration,
        block: () -> T,
    ): T = assertTimeoutPreemptively(limit, ThrowingSupplier { block() })

    @Test
    fun `builds a 100000 deep JSON nesting without recursion`() {
        val depth = 100_000
        val text = "[".repeat(depth) + "1" + "]".repeat(depth)
        val docs = timed(Duration.ofSeconds(20)) { checkNotNull(JsonTrees.json(text, JsonDialect.STRICT) { false }) }
        var node: JsonValue? = docs.single().root
        var levels = 0
        while (node is JsonArray) {
            levels++
            node = node.items.single()
        }
        assertEquals(depth, levels)
        assertEquals(JsonScalar(depth, depth + 1, ScalarKind.INTEGER, "1"), node)
    }

    @Test
    fun `builds 100000 nested objects`() {
        val depth = 100_000
        val text = "{\"a\":".repeat(depth) + "null" + "}".repeat(depth)
        val docs = timed(Duration.ofSeconds(20)) { checkNotNull(JsonTrees.json(text, JsonDialect.JSONC) { false }) }
        var node: JsonValue? = docs.single().root
        var levels = 0
        while (node is JsonObject) {
            levels++
            node = node.members.single().value
        }
        assertEquals(depth, levels)
    }

    @Test
    fun `builds 8 MiB of JSON in under 10 seconds`() {
        val text = "[" + "{\"key\":\"value\",\"n\":12},".repeat(370_000) + "{}]"
        assertTrue(text.length > 8 * 1024 * 1024)
        val docs = timed(Duration.ofSeconds(10)) { checkNotNull(JsonTrees.json(text, JsonDialect.STRICT) { false }) }
        assertEquals(370_001, (docs.single().root as JsonArray).items.size)
    }

    @Test
    fun `asks for cancellation every 1024 tokens`() {
        val text = "[" + "1,".repeat(10_000) + "1]"
        var asked = 0
        val docs =
            JsonTrees.json(text, JsonDialect.STRICT) {
                asked++
                asked == 3
            }
        assertNull(docs)
        assertEquals(3, asked)
    }

    @Test
    fun `does not expand a YAML alias bomb`() {
        val text =
            buildString {
                append("a: &a [x, x, x, x, x, x, x, x, x]\n")
                for ((previous, name) in "abcdefghi".zipWithNext()) {
                    val refs = List(9) { "*$previous" }.joinToString(", ")
                    append("$name: &$name [$refs]\n")
                }
            }
        val root = timed(Duration.ofSeconds(5)) { JsonTrees.yaml(text) { false } }?.single()?.root as? JsonObject
        val last = root?.members?.last()?.value as? JsonArray
        assertEquals(List(9) { ScalarKind.ALIAS }, last?.items?.map { (it as JsonScalar).kind })
    }

    @Test
    fun `refuses a 100000 deep YAML nesting`() {
        val text = "[".repeat(100_000)
        assertEquals(emptyList<JsonDocument>(), timed(Duration.ofSeconds(20)) { JsonTrees.yaml(text) { false } })
    }

    @Test
    fun `builds 8 MiB of YAML in under 10 seconds`() {
        val text = "items:\n" + "  - {key: value, n: 12}\n".repeat(370_000)
        assertTrue(text.length > 8 * 1024 * 1024)
        val docs = timed(Duration.ofSeconds(10)) { checkNotNull(JsonTrees.yaml(text) { false }) }
        val items = (docs.single().root as JsonObject).members.single().value as JsonArray
        assertEquals(370_000, items.items.size)
    }

    @Test
    fun `asks for YAML cancellation every 1024 events`() {
        var asked = 0
        val docs =
            JsonTrees.yaml("[" + "1,".repeat(10_000) + "1]") {
                asked++
                asked == 3
            }
        assertNull(docs)
        assertEquals(3, asked)
    }
}
