package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.validate.SchemaFixtures.check
import dev.sluide.jsonschema.validate.SchemaFixtures.deployment
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeRef
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeStore
import dev.sluide.jsonschema.validate.SchemaFixtures.json
import dev.sluide.jsonschema.validate.SchemaFixtures.packageJson
import dev.sluide.jsonschema.validate.SchemaFixtures.yaml
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

/** Documents against the bundled schemas, and what the tree tells the library (YAML typing, aliases, documents). */
class SchemaDocumentsTest {
    @TempDir
    lateinit var cache: Path

    private fun underlined(
        findings: List<SchemaFinding>,
        text: String,
    ) = findings.map { text.substring(it.start, it.end) }

    private fun yamlFindings(
        schema: String,
        text: String,
    ): List<List<SchemaFinding>> {
        val store = fakeStore(cache, mapOf("s.json" to schema))
        return yaml(text).map { check(store, fakeRef("s.json"), it, text) }
    }

    @Test
    fun `a valid package json has no findings`() {
        val text = """{"name": "demo", "version": "1.0.0", "type": "module", "scripts": {"build": "tsc"}}"""

        assertEquals(emptyList<SchemaFinding>(), check(SchemaFixtures.realStore(cache), packageJson, json(text), text))
    }

    @Test
    fun `an invalid package json reports each mistake at its value`() {
        val text = """{"name": "demo", "version": 1, "scripts": {"build": 5}, "type": "esm"}"""

        val found = check(SchemaFixtures.realStore(cache), packageJson, json(text), text)

        assertEquals(listOf("1", "5", "\"esm\""), underlined(found, text))
        assertEquals(listOf("type", "type", "enum"), found.map { it.keyword })
        assertEquals("Expected one of: \"commonjs\", \"module\".", found.last().message)
    }

    @Test
    fun `a Kubernetes Deployment with three mistakes gives three findings at the right places`() {
        val text =
            """
            apiVersion: apps/v1
            kind: Deploymnt
            metadata:
              name: web
            spec:
              replicaz: 3
              selector:
                matchLabels:
                  app: web
              template:
                spec:
                  containers:
                    - name: web
                      image: nginx
                      ports:
                        - containerPort: "eighty"
            """.trimIndent()
        val store = SchemaFixtures.realStore(cache)

        val found = check(store, deployment, yaml(text).single(), text)

        assertEquals(listOf("Deploymnt", "replicaz", "\"eighty\""), underlined(found, text))
        assertEquals(listOf("enum", "additionalProperties", "type"), found.map { it.keyword })
        assertEquals(
            listOf(
                "Expected one of: \"Deployment\".",
                "Unknown key \"replicaz\".",
                "Expected an integer, found a string.",
            ),
            found.map { it.message },
        )
    }

    @Test
    fun `findings come in text order`() {
        val schema = """{"properties":{"a":{"type":"string"},"b":{"type":"string"},"c":{"type":"string"}}}"""
        val store = fakeStore(cache, mapOf("s.json" to schema))
        val text = """{"c": 1, "a": 2, "b": 3}"""

        val found = check(store, fakeRef("s.json"), json(text), text)

        assertEquals(listOf("1", "2", "3").sorted(), underlined(found, text).sorted())
        assertEquals(found.map { it.start }.sorted(), found.map { it.start })
    }

    @Test
    fun `a finding that starts earlier comes first, though the library names it later`() {
        val schema = """{"properties":{"a":{"type":"string"}},"required":["z"]}"""
        val text = """{"a": 1}"""
        val store = fakeStore(cache, mapOf("s.json" to schema))

        val found = check(store, fakeRef("s.json"), json(text), text)

        assertEquals(listOf("required", "type"), found.map { it.keyword })
    }

    @Test
    fun `a finding that starts earlier comes first even when it ends later`() {
        val schema = """{"properties":{"a":{"type":"string"}},"maxProperties":0}"""
        val text = """{"a": 1}"""
        val store = fakeStore(cache, mapOf("s.json" to schema))

        val found = check(store, fakeRef("s.json"), json(text), text)

        assertEquals(listOf("maxProperties", "type"), found.map { it.keyword })
    }

    @Test
    fun `of two findings that start together the shorter comes first`() {
        val schema = """{"required":["z"],"maxProperties":0}"""
        val text = """{"a": 1}"""
        val store = fakeStore(cache, mapOf("s.json" to schema))

        val found = check(store, fakeRef("s.json"), json(text), text)

        assertEquals(listOf("required", "maxProperties"), found.map { it.keyword })
        assertEquals(listOf("{", text), underlined(found, text))
    }

    @Test
    fun `YAML 1_2 typing makes on yes a string, not a boolean`() {
        val schema = """{"properties":{"on":{"type":"boolean"},"off":{"type":"boolean"}}}"""
        val text = "on: yes\noff: false\n"

        val found = yamlFindings(schema, text).single()

        assertEquals(listOf("Expected a boolean, found a string."), found.map { it.message })
        assertEquals(listOf("yes"), underlined(found, text))
    }

    @Test
    fun `a YAML integer and a float are told apart`() {
        val schema = """{"properties":{"a":{"type":"integer"},"b":{"type":"integer"},"c":{"type":"number"}}}"""
        val text = "a: 0x1F\nb: 1.5\nc: 3\n"

        val found = yamlFindings(schema, text).single()

        assertEquals(listOf("1.5"), underlined(found, text))
        assertEquals("Expected an integer, found a number.", found.single().message)
    }

    @Test
    fun `an alias value validates as anything and is no missing key`() {
        val schema = """{"required":["a","b"],"properties":{"a":{"type":"string"},"b":{"type":"string"}}}"""
        val text = "a: &x hello\nb: *x\n"

        assertEquals(emptyList<SchemaFinding>(), yamlFindings(schema, text).single())
    }

    @Test
    fun `an alias beside a real mistake leaves only the mistake`() {
        val schema = """{"properties":{"a":{"type":"string"},"b":{"type":"string","enum":["q"]}}}"""
        val text = "x: &x hello\na: 1\nb: *x\n"

        val found = yamlFindings(schema, text).single()

        assertEquals(listOf("1"), underlined(found, text))
    }

    @Test
    fun `each document of a multi-document YAML text validates on its own`() {
        val schema = """{"properties":{"kind":{"type":"string"}},"required":["kind"]}"""
        val text = "kind: a\n---\nkind: 5\n---\nname: b\n"

        val found = yamlFindings(schema, text)

        assertEquals(listOf(0, 1, 1), found.map { it.size })
        assertEquals("5", text.substring(found[1][0].start, found[1][0].end))
        assertEquals(listOf("required"), found[2].map { it.keyword })
        assertEquals("n", text.substring(found[2][0].start, found[2][0].end))
        assertTrue(found[2][0].start > found[1][0].start)
    }

    @Test
    fun `a document without a value has no findings`() {
        val store = fakeStore(cache, mapOf("s.json" to """{"type":"object"}"""))

        assertEquals(emptyList<SchemaFinding>(), check(store, fakeRef("s.json"), json("  "), "  "))
    }

    @Test
    fun `a schema that is not available gives no findings`() {
        val store = fakeStore(cache, emptyMap())

        assertEquals(emptyList<SchemaFinding>(), check(store, fakeRef("missing.json"), json("1"), "1"))
    }

    @Test
    fun `a schema with a type that is no name still gives the library's message`() {
        val store = fakeStore(cache, mapOf("s.json" to """{"type": 12}"""))

        val found = check(store, fakeRef("s.json"), json("[]"), "[]")

        assertTrue(found.all { it.message.isNotEmpty() }, found.toString())
    }

    @Test
    fun `a schema the library refuses gives no findings`() {
        val store = fakeStore(cache, mapOf("s.json" to """{"${'$'}ref": "https://elsewhere.test/missing.json"}"""))

        assertEquals(emptyList<SchemaFinding>(), check(store, fakeRef("s.json"), json("[]"), "[]"))
    }
}
