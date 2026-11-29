package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class JsonTreesTest {
    private fun json(
        text: String,
        dialect: JsonDialect = JsonDialect.STRICT,
    ) = dump(JsonTrees.json(text, dialect) { false })

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{"a": 1}|{a@1-4: integer:1@6-7}@0-8 doc@0-8""",
            """[1, "x", true, null]|[integer:1@1-2, string:x@4-7, boolean:true@9-13, null:null@15-19]@0-20 doc@0-20""",
            """{"a":{"b":[]}}|{a@1-4: {b@6-9: []@10-12}@5-13}@0-14 doc@0-14""",
            """[[],{}]|[[]@1-3, {}@4-6]@0-7 doc@0-7""",
            """"s"|string:s@0-3 doc@0-3""",
            """false|boolean:false@0-5 doc@0-5""",
        ],
    )
    fun `builds values with their ranges`(
        text: String,
        expected: String,
    ) {
        assertEquals(expected, json(text))
    }

    @ParameterizedTest(name = "[{0}] is {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "1|integer",
            "-12|integer",
            "0|integer",
            "9|integer",
            "-90|integer",
            "1.5|number",
            "1e3|number",
            "-1E+3|number",
            "2.0e-2|number",
        ],
    )
    fun `types a number by its fraction or exponent and keeps its literal`(
        text: String,
        kind: String,
    ) {
        assertEquals("$kind:$text@0-${text.length} doc@0-${text.length}", json(text))
    }

    @Test
    fun `unescapes keys and string values and keeps the source range with the quotes`() {
        val text = """{"aA\"":"x\ny"}"""
        val doc = JsonTrees.json(text, JsonDialect.STRICT) { false }!!.single()
        val member = (doc.root as JsonObject).members.single()
        assertEquals("aA\"", member.key)
        assertEquals(1, member.keyStart)
        assertEquals(text.indexOf(':'), member.keyEnd)
        assertEquals(JsonScalar(text.indexOf(':') + 1, text.length - 1, ScalarKind.STRING, "x\ny"), member.value)
    }

    @ParameterizedTest(name = "[{0}]")
    @CsvSource(delimiter = '|', value = ["''|none doc@0-0", "'  '|none doc@0-2"])
    fun `a blank text is one document without a root`(
        text: String,
        expected: String,
    ) {
        assertEquals(expected, json(text))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """/*c*/{"a":[1,],}|{a@6-9: [integer:1@11-12]@10-14}@5-16 doc@0-16""",
            """[1] // x|[integer:1@1-2]@0-3 doc@0-8""",
        ],
    )
    fun `accepts comments and trailing commas`(
        text: String,
        expected: String,
    ) {
        assertEquals(expected, json(text, JsonDialect.JSONC))
        assertEquals(expected, json(text, JsonDialect.STRICT))
    }

    @ParameterizedTest(name = "[{0}] is a syntax error")
    @CsvSource(delimiter = '|', value = ["""{"a":""", """{"a" 1}""", "[1 2]", "1 2", "{,}"])
    fun `a syntax error gives no documents`(text: String) {
        assertEquals(emptyList<JsonDocument>(), JsonTrees.json(text, JsonDialect.STRICT) { false })
    }

    @Test
    fun `nesting deeper than 200 gives no documents like YAML`() {
        val ok = JsonTrees.json("[".repeat(200) + "]".repeat(200), JsonDialect.STRICT) { false }
        assertEquals(1, ok?.size)
        val okObjects = JsonTrees.json("{\"a\":".repeat(200) + "1" + "}".repeat(200), JsonDialect.STRICT) { false }
        assertEquals(1, okObjects?.size)
        assertEquals(
            emptyList<JsonDocument>(),
            JsonTrees.json("[".repeat(201) + "]".repeat(201), JsonDialect.STRICT) { false },
        )
        assertEquals(
            emptyList<JsonDocument>(),
            JsonTrees.json("{\"a\":".repeat(201) + "1" + "}".repeat(201), JsonDialect.JSONC) { false },
        )
    }

    @Test
    fun `JSON Lines has no tree`() {
        assertEquals(emptyList<JsonDocument>(), JsonTrees.json("{\"a\":1}\n", JsonDialect.LINES) { false })
    }

    @Test
    fun `a byte order mark is skipped`() {
        assertEquals("integer:1@1-2 doc@0-2", json("\uFEFF1"))
    }

    @Test
    fun `returns null when cancelled`() {
        val text = "[" + "1,".repeat(5000) + "1]"
        assertNull(JsonTrees.json(text, JsonDialect.JSONC) { true })
    }
}
