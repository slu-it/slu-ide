package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.validate.SchemaFixtures.check
import dev.sluide.jsonschema.validate.SchemaFixtures.compose
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeRef
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeStore
import dev.sluide.jsonschema.validate.SchemaFixtures.json
import dev.sluide.jsonschema.validate.SchemaFixtures.workflow
import dev.sluide.jsonschema.validate.SchemaFixtures.yaml
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

/** The errors the library reports besides the real mistakes: what is dropped, merged and summarised. */
class SchemaNoiseTest {
    @TempDir
    lateinit var cache: Path

    private val draft2020 = """"${'$'}schema":"https://json-schema.org/draft/2020-12/schema""""

    private fun findings(
        schema: String,
        text: String,
    ): List<SchemaFinding> = SchemaFixtures.jsonFindings(cache, schema, text)

    private fun underlined(
        found: List<SchemaFinding>,
        text: String,
    ) = found.map { text.substring(it.start, it.end) }

    @Test
    fun `a GitHub workflow with three mistakes gives three findings`() {
        val text =
            """
            name: CI
            on:
              push:
                branches: [main]
            foo: 1
            permissions:
              contents: write-all
            jobs:
              build:
                runs-on: ubuntu-latest
                timeout-minutes: "ten"
                steps:
                  - uses: actions/checkout@v4
                  - run: npm test
            """.trimIndent()

        val found = check(SchemaFixtures.realStore(cache), workflow, yaml(text).single(), text)

        assertEquals(listOf("foo", "write-all", "\"ten\""), underlined(found, text))
        assertEquals(
            listOf(
                "Unknown key \"foo\".",
                "Expected one of: \"read\", \"write\", \"none\".",
                "Does not match any of the allowed forms.",
            ),
            found.map { it.message },
        )
        assertEquals(listOf("additionalProperties", "enum", "oneOf"), found.map { it.keyword })
    }

    @Test
    fun `a compose file reports its two mistakes and not the keys it fails to evaluate`() {
        val text =
            """
            services:
              web:
                image: nginx
                bogus: 1
                ports: 8080
                pull_policy: sometimes
            """.trimIndent()

        val found = check(SchemaFixtures.realStore(cache), compose, yaml(text).single(), text)

        assertEquals(listOf("8080", "sometimes"), underlined(found, text))
        assertEquals(listOf("type", "pattern"), found.map { it.keyword })
    }

    @Test
    fun `a valid compose file has no findings`() {
        val text = "services:\n  web:\n    image: nginx\n    ports:\n      - \"80:80\"\n"

        assertEquals(
            emptyList<SchemaFinding>(),
            check(SchemaFixtures.realStore(cache), compose, yaml(text).single(), text),
        )
    }

    @Test
    fun `an unevaluated key is reported when nothing deeper is wrong`() {
        val schema = """{$draft2020,"properties":{"k":{}},"unevaluatedProperties":false}"""

        val found = findings(schema, """{"k": 1, "q": 2}""")

        assertEquals(listOf("Unknown key \"q\"."), found.map { it.message })
    }

    @Test
    fun `unevaluated keys are dropped while a value below them is wrong`() {
        val schema =
            """{$draft2020,"allOf":[{"properties":{"p":{"type":"integer"}}}],"properties":{"k":{}},""" +
                """"unevaluatedProperties":false}"""
        val text = """{"p": "x", "q": 1}"""

        val found = findings(schema, text)

        assertEquals(listOf("type"), found.map { it.keyword })
        assertEquals(listOf("\"x\""), underlined(found, text))
    }

    @Test
    fun `unevaluated items are dropped while an item below is wrong`() {
        val schema =
            """{$draft2020,"allOf":[{"prefixItems":[{"type":"integer"}]}],"unevaluatedItems":false}"""

        val found = findings(schema, """["x", 2]""")

        assertEquals(listOf("type"), found.map { it.keyword })
    }

    @Test
    fun `a oneOf reports the errors of the branch that got furthest`() {
        val schema =
            """{"oneOf":[{"type":"string"},{"type":"object","properties":{"a":{"type":"integer"}}}]}"""
        val text = """{"a": "x"}"""

        val found = findings(schema, text)

        assertEquals(listOf("Expected an integer, found a string."), found.map { it.message })
        assertEquals(listOf("\"x\""), underlined(found, text))
    }

    @Test
    fun `a branch with an unknown key counts as deeper than one that fails at the value`() {
        val schema =
            """{"anyOf":[{"type":"string"},{"type":"object","properties":{"a":{}},"additionalProperties":false}]}"""
        val text = """{"a": 1, "b": 2}"""

        val found = findings(schema, text)

        assertEquals(listOf("Unknown key \"b\"."), found.map { it.message })
        assertEquals(listOf("\"b\""), underlined(found, text))
    }

    @Test
    fun `with equal depth the branch with fewer errors wins`() {
        val schema =
            """{"oneOf":[{"properties":{"x":{"type":"string"},"y":{"type":"string"}}},""" +
                """{"properties":{"x":{"type":"string"},"y":{"type":"number"}}}]}"""
        val text = """{"x": 1, "y": 2}"""

        val found = findings(schema, text)

        assertEquals(listOf("1"), underlined(found, text))
    }

    @Test
    fun `when no branch is clearly best one summary stands at the value`() {
        val schema = """{"oneOf":[{"type":"string"},{"type":"integer"}]}"""
        val text = "[true]"

        val found = findings("""{"items":$schema}""", text)

        assertEquals(listOf("Does not match any of the allowed forms."), found.map { it.message })
        assertEquals(listOf("oneOf"), found.map { it.keyword })
        assertEquals(listOf("true"), underlined(found, text))
    }

    @Test
    fun `an anyOf with no best branch is summarised the same way`() {
        val found = findings("""{"anyOf":[{"type":"string"},{"type":"integer"}]}""", "true")

        assertEquals(listOf("Does not match any of the allowed forms."), found.map { it.message })
        assertEquals(listOf("anyOf"), found.map { it.keyword })
    }

    @Test
    fun `an anyOf applied to two items is summarised for each item`() {
        val text = "[true, false]"

        val found = findings("""{"items":{"anyOf":[{"type":"string"},{"type":"integer"}]}}""", text)

        assertEquals(listOf("true", "false"), underlined(found, text))
        assertEquals(listOf("anyOf", "anyOf"), found.map { it.keyword })
    }

    @Test
    fun `an anyOf applied to two properties keeps each one's best branch`() {
        val branches = """"anyOf":[{"type":"string"},{"type":"object","properties":{"n":{"type":"integer"}}}]"""
        val schema = """{"properties":{"a":{$branches},"b":{$branches}}}"""
        val text = """{"a": {"n": "x"}, "b": {"n": "y"}}"""

        val found = findings(schema, text)

        assertEquals(listOf("\"x\"", "\"y\""), underlined(found, text))
    }

    @Test
    fun `an anyOf inside a branch that ties is summarised and the deeper branch wins around it`() {
        val schema =
            """{"oneOf":[{"properties":{"a":{"anyOf":[{"type":"string"},{"type":"integer"}]}}},{"required":["b"]}]}"""
        val text = """{"a": true}"""

        val found = findings(schema, text)

        assertEquals(listOf("Does not match any of the allowed forms."), found.map { it.message })
        assertEquals(listOf("true"), underlined(found, text))
    }

    @Test
    fun `the summary of an inner anyOf loses to a deeper branch around it`() {
        val schema =
            """{"oneOf":[{"properties":{"a":{"anyOf":[{"type":"string"},{"type":"integer"}]}}},""" +
                """{"properties":{"b":{"properties":{"c":{"type":"integer"}}}}}]}"""
        val text = """{"a": true, "b": {"c": "x"}}"""

        val found = findings(schema, text)

        assertEquals(listOf("\"x\""), underlined(found, text))
    }

    @Test
    fun `a oneOf inside the best branch is judged on its own`() {
        val schema =
            """{"oneOf":[{"type":"string"},{"type":"object","properties":{"a":""" +
                """{"oneOf":[{"type":"string"},{"type":"integer"}]}}}]}"""
        val text = """{"a": true}"""

        val found = findings(schema, text)

        assertEquals(listOf("Does not match any of the allowed forms."), found.map { it.message })
        assertEquals(listOf("true"), underlined(found, text))
    }

    @Test
    fun `the same oneOf applied to two items is judged for each item`() {
        val schema =
            """{"items":{"oneOf":[{"type":"string"},{"type":"object","properties":{"a":{"type":"integer"}}}]}}"""
        val text = """[{"a": "x"}, {"a": "y"}]"""

        val found = findings(schema, text)

        assertEquals(listOf("\"x\"", "\"y\""), underlined(found, text))
    }

    @Test
    fun `a oneOf that matches more than one branch keeps its own error`() {
        val found = findings("""{"oneOf":[{"type":"integer"},{"type":"number"}]}""", "1")

        assertEquals(listOf("oneOf"), found.map { it.keyword })
    }

    @Test
    fun `a property named like a keyword is no branch`() {
        val schema = """{"properties":{"oneOf":{"properties":{"0":{"type":"string"}}}}}"""
        val text = """{"oneOf": {"0": 1}}"""

        val found = findings(schema, text)

        assertEquals(listOf("1"), underlined(found, text))
        assertEquals(listOf("type"), found.map { it.keyword })
    }

    @Test
    fun `the same error of two schemas at one place is reported once`() {
        val found = findings("""{"allOf":[{"type":"string"},{"type":"string"}]}""", "1")

        assertEquals(listOf("type"), found.map { it.keyword })
    }

    @Test
    fun `two unknown keys in one object are two findings`() {
        val text = """{"a": 1, "b": 2}"""

        val found = findings("""{"additionalProperties":false}""", text)

        assertEquals(listOf("\"a\"", "\"b\""), underlined(found, text))
    }

    @Test
    fun `two findings of different keywords at one value both stay`() {
        val found = findings("""{"type":"string","minimum":1,"enum":["a"]}""", "5")

        assertEquals(listOf("enum", "type"), found.map { it.keyword }.sorted())
    }

    @Test
    fun `a missing required key from two schemas is one finding that lists each name once`() {
        val found = findings("""{"allOf":[{"required":["a","b"]},{"required":["b","c"]}]}""", "{}")

        assertEquals(listOf(listOf("a", "b", "c")), found.map { it.missing })
    }

    @Test
    fun `a store without the schema of a second reference still validates the first`() {
        val store =
            fakeStore(cache, mapOf("s.json" to """{"${'$'}ref":"t.json"}""", "t.json" to """{"type":"string"}"""))

        val found = check(store, fakeRef("s.json"), json("1"), "1")

        assertEquals(listOf("type"), found.map { it.keyword })
    }
}
