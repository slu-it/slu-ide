package dev.sluide.jsonschema

import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonTrees
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** What the matcher is told about a document: `$schema`, `apiVersion` and `kind` of its root object. */
class DocumentHintsTest {
    private fun json(text: String) = JsonTrees.json(text, JsonDialect.STRICT) { false }!!.single()

    private fun yaml(text: String) = JsonTrees.yaml(text) { false }!!

    @Test
    fun `a JSON root with the three keys gives all three`() {
        val doc = json("""{"${'$'}schema": "https://x.test/s.json", "apiVersion": "apps/v1", "kind": "Deployment"}""")

        assertEquals(DocumentHints("https://x.test/s.json", "apps/v1", "Deployment"), DocumentHints.of(doc))
    }

    @Test
    fun `a key that is absent or not a string is null`() {
        val doc = json("""{"apiVersion": 1, "kind": ["Pod"], "other": "x"}""")

        assertEquals(DocumentHints(null, null, null), DocumentHints.of(doc))
    }

    @Test
    fun `a YAML scalar of another type than string is no hint`() {
        val doc = yaml("kind: yes\napiVersion: 'v1'\n${'$'}schema: true\n").single()

        // `yes` is a string in YAML 1.2, `true` is a boolean
        assertEquals(DocumentHints(null, "v1", "yes"), DocumentHints.of(doc))
    }

    @Test
    fun `a root that is no object or no value has no hints`() {
        assertEquals(DocumentHints(null, null, null), DocumentHints.of(json("""["kind"]""")))
        assertEquals(DocumentHints(null, null, null), DocumentHints.of(json("  ")))
    }

    @Test
    fun `each YAML document has its own hints`() {
        val docs = yaml("kind: Pod\n---\nkind: Service\napiVersion: v1\n")

        assertEquals(
            listOf(DocumentHints(null, null, "Pod"), DocumentHints(null, "v1", "Service")),
            docs.map { DocumentHints.of(it) },
        )
    }
}
