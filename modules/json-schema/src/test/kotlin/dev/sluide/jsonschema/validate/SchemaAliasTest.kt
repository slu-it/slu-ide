package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.validate.SchemaFixtures.check
import dev.sluide.jsonschema.validate.SchemaFixtures.compose
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeRef
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeStore
import dev.sluide.jsonschema.validate.SchemaFixtures.workflow
import dev.sluide.jsonschema.validate.SchemaFixtures.yaml
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

/** What a YAML alias or a `<<` merge key does to the choice between branches and to the keys nobody evaluated. */
class SchemaAliasTest {
    @TempDir
    lateinit var cache: Path

    private val draft2020 = """"${'$'}schema":"https://json-schema.org/draft/2020-12/schema""""

    private fun findings(
        schema: String,
        text: String,
    ): List<SchemaFinding> {
        val store = fakeStore(cache, mapOf("s.json" to schema))
        return check(store, fakeRef("s.json"), yaml(text).single(), text, yaml = true)
    }

    @Test
    fun `a branch that fails only at an alias counts as matched`() {
        val schema =
            """{"oneOf":[{"properties":{"a":{"type":"string"}},"required":["a"]},{"required":["b"]}]}"""

        assertEquals(emptyList<SchemaFinding>(), findings(schema, "x: &x hi\na: *x\n"))
    }

    @Test
    fun `an alias in a branch that is judged deeper than the other still shows the mistake beside it`() {
        val schema =
            """{"oneOf":[{"properties":{"a":{"type":"string"},"c":{"type":"integer"}}},{"required":["b"]}]}"""
        val text = "x: &x hi\na: *x\nc: nope\n"

        val found = findings(schema, text)

        assertEquals(listOf("type"), found.map { it.keyword })
        assertEquals("nope", text.substring(found.single().start, found.single().end))
    }

    @Test
    fun `an anyOf inside a oneOf whose branches fail only at an alias leaves the outer branch matched`() {
        val schema =
            """{"oneOf":[{"type":"string"},{"properties":{"a":{"anyOf":[{"type":"string"},{"type":"integer"}]}}}]}"""

        assertEquals(emptyList<SchemaFinding>(), findings(schema, "x: &x [1]\na: *x\n"))
    }

    @Test
    fun `an anyOf with a branch that fails only at an alias is matched too`() {
        val schema = """{"anyOf":[{"properties":{"a":{"type":"string"}}},{"required":["b"]}]}"""

        assertEquals(emptyList<SchemaFinding>(), findings(schema, "x: &x 5\na: *x\n"))
    }

    @Test
    fun `an alias below an object counts as an error below for the keys it left unevaluated`() {
        val schema =
            """{$draft2020,"allOf":[{"properties":{"p":{"type":"string"}}}],"properties":{"k":{}},""" +
                """"unevaluatedProperties":false}"""

        assertEquals(emptyList<SchemaFinding>(), findings(schema, "k: &x 1\np: *x\n"))
    }

    @Test
    fun `a workflow with an alias for runs-on and for steps has no findings`() {
        val text =
            """
            name: CI
            on: push
            env:
              RUNNER: &r ubuntu-latest
            jobs:
              first:
                runs-on: ubuntu-latest
                steps: &s
                  - uses: actions/checkout@v4
                  - run: npm test
              second:
                runs-on: *r
                steps: *s
              third:
                runs-on: ubuntu-latest
                steps: *s
            """.trimIndent()
        val store = SchemaFixtures.realStore(cache)

        assertEquals(emptyList<SchemaFinding>(), check(store, workflow, yaml(text).single(), text))
    }

    @Test
    fun `a compose file with an alias for environment has no findings`() {
        val text =
            """
            x-env: &env
              A: "1"
            services:
              web:
                image: nginx
                environment: *env
            """.trimIndent()

        assertEquals(
            emptyList<SchemaFinding>(),
            check(SchemaFixtures.realStore(cache), compose, yaml(text).single(), text),
        )
    }

    @Test
    fun `a compose file that merges a common block has no findings for the merge key`() {
        val text =
            """
            x-common: &common
              image: nginx
            services:
              web:
                <<: *common
                ports:
                  - "80:80"
            """.trimIndent()

        assertEquals(
            emptyList<SchemaFinding>(),
            check(SchemaFixtures.realStore(cache), compose, yaml(text).single(), text),
        )
    }

    @Test
    fun `an object with a merge key is not asked for the keys the merge may bring, and is checked for the rest`() {
        val schema =
            """{"required":["image"],"additionalProperties":false,""" +
                """"properties":{"base":{},"ports":{"type":"integer"}}}"""
        val text = "base: &b {}\n<<: *b\nports: many\n"

        val found = findings(schema, text)

        assertEquals(listOf("type"), found.map { it.keyword })
        assertEquals("many", text.substring(found.single().start, found.single().end))
    }

    @Test
    fun `a literal merge key in a JSON text is an ordinary key`() {
        val schema = """{"required":["image"],"additionalProperties":false,"properties":{"ports":{}}}"""
        val store = fakeStore(cache, mapOf("s.json" to schema))
        val text = """{"<<": 1}"""
        val doc = SchemaFixtures.json(text)

        val asJson = check(store, fakeRef("s.json"), doc, text)
        val asYaml = check(store, fakeRef("s.json"), doc, text, yaml = true)

        assertEquals(listOf("additionalProperties", "required"), asJson.map { it.keyword }.sorted())
        assertEquals(emptyList<SchemaFinding>(), asYaml)
    }

    @Test
    fun `an object without a merge key is asked for its required keys as before`() {
        val found = findings("""{"required":["image"]}""", "ports: 1\n")

        assertEquals(listOf("required"), found.map { it.keyword })
    }

    @Test
    fun `a branch that fails only at the keys a merge key may bring counts as matched`() {
        val schema = """{"properties":{"m":{"oneOf":[{"required":["a"]},{"required":["b"]}]}}}"""

        assertEquals(emptyList<SchemaFinding>(), findings(schema, "base: &b {}\nm:\n  <<: *b\n"))
    }
}
