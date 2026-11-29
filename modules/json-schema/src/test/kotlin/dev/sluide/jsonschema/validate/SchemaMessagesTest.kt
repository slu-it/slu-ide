package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonyaml.PathSegment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Path
import java.util.stream.Stream

/** The message, keyword and range of one finding per keyword, on small schemas. */
class SchemaMessagesTest {
    @TempDir
    lateinit var cache: Path

    private fun findings(
        schema: String,
        text: String,
    ): List<SchemaFinding> = SchemaFixtures.jsonFindings(cache, schema, text)

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    fun `a violation reads in our words and is underlined where it is`(
        name: String,
        schema: String,
        text: String,
        message: String,
        keyword: String,
        underlined: String,
    ) {
        val found = findings(schema, text).single()

        assertEquals(message, found.message)
        assertEquals(keyword, found.keyword)
        assertEquals(underlined, text.substring(found.start, found.end))
    }

    @Test
    fun `a library message is English whatever the default locale is`() {
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMAN)
        try {
            val found = findings("""{"multipleOf":3}""", "4").single()

            assertTrue(found.message.startsWith("Must be multiple of 3"), found.message)
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    @Test
    fun `a nested finding names its instance path`() {
        val schema = """{"properties":{"a":{"items":{"type":"string"}}}}"""

        val found = findings(schema, """{"a": ["x", 1]}""").single()

        assertEquals(listOf(PathSegment.Key("a"), PathSegment.Index(1)), found.path)
        assertNull(found.missing)
    }

    @Test
    fun `an unknown key names the object that holds it in its path`() {
        val schema = """{"properties":{"o":{"properties":{"a":{}},"additionalProperties":false}}}"""

        val found = findings(schema, """{"o": {"a": 1, "foo": 2}}""").single()

        assertEquals(listOf(PathSegment.Key("o")), found.path)
    }

    @Test
    fun `missing required keys are one finding per object at its first character`() {
        val schema = """{"type":"object","required":["a","b","c"]}"""
        val text = """  {"b": 1}"""

        val found = findings(schema, text).single()

        assertEquals("Missing required keys: \"a\", \"c\".", found.message)
        assertEquals("required", found.keyword)
        assertEquals(listOf("a", "c"), found.missing)
        assertEquals("{", text.substring(found.start, found.end))
    }

    @Test
    fun `one missing required key reads in the singular`() {
        val found = findings("""{"required":["a"]}""", "{}").single()

        assertEquals("Missing required key: \"a\".", found.message)
        assertEquals(listOf("a"), found.missing)
    }

    @Test
    fun `required keys missing from two objects are two findings`() {
        val schema = """{"items":{"required":["a"]}}"""

        val found = findings(schema, """[{}, {"a": 1}, {"b": 2}]""")

        assertEquals(listOf(listOf(PathSegment.Index(0)), listOf(PathSegment.Index(2))), found.map { it.path })
    }

    @Test
    fun `a message of another keyword is the library's, cut at 200 characters`() {
        val schema = """{"multipleOf":3}"""

        val found = findings(schema, "4").single()

        assertEquals("multipleOf", found.keyword)
        assertTrue(found.message.isNotEmpty() && found.message.length <= 200, found.message)
        val long = findings("""{"not":{"enum":[${(1..80).joinToString { "\"value-$it\"" }}]}}""", "\"value-1\"")
        assertEquals(199, long.single().message.length)
        assertTrue(long.single().message.endsWith("…"))
    }

    @Test
    fun `a pattern longer than 100 characters is cut in the message`() {
        val pattern = "^" + "a".repeat(150)

        val found = findings("""{"pattern":"$pattern"}""", "\"b\"").single()

        assertEquals("Does not match the pattern \"" + pattern.take(100) + "…\".", found.message)
    }

    @Test
    fun `an enum of many values lists ten and an ellipsis`() {
        val values = (1..25).joinToString { "\"v$it\"" }

        val found = findings("""{"enum":[$values]}""", "\"nope\"").single()

        assertEquals("Expected one of: " + (1..10).joinToString(", ") { "\"v$it\"" } + ", ….", found.message)
    }

    @Test
    fun `an enum of exactly ten values lists them all`() {
        val values = (1..10).joinToString { "\"v$it\"" }

        val found = findings("""{"enum":[$values]}""", "\"nope\"").single()

        assertEquals("Expected one of: " + (1..10).joinToString(", ") { "\"v$it\"" } + ".", found.message)
    }

    @Test
    fun `an enum shows numbers and null as written`() {
        val found = findings("""{"enum":[1, null, true, {"a":1}, "1", "null"]}""", "\"x\"").single()

        assertEquals("Expected one of: 1, null, true, {\"a\":1}, \"1\", \"null\".", found.message)
    }

    companion object {
        @JvmStatic
        fun cases(): Stream<Arguments> =
            Stream.of(
                case(
                    "type",
                    """{"properties":{"a":{"type":"number"}}}""",
                    """{"a": "x"}""",
                    "Expected a number, found a string.",
                    "type",
                    "\"x\"",
                ),
                case(
                    "type object",
                    """{"type":"object"}""",
                    "[1]",
                    "Expected an object, found an array.",
                    "type",
                    "[1]",
                ),
                case(
                    "type integer",
                    """{"type":"integer"}""",
                    "1.5",
                    "Expected an integer, found a number.",
                    "type",
                    "1.5",
                ),
                case(
                    "type boolean",
                    """{"type":"boolean"}""",
                    "null",
                    "Expected a boolean, found null.",
                    "type",
                    "null",
                ),
                case(
                    "type several",
                    """{"type":["string","null"]}""",
                    "5",
                    "Expected a string or null, found an integer.",
                    "type",
                    "5",
                ),
                case(
                    "enum",
                    """{"enum":["x","y","z"]}""",
                    "\"w\"",
                    "Expected one of: \"x\", \"y\", \"z\".",
                    "enum",
                    "\"w\"",
                ),
                case("const", """{"const":"x"}""", "\"y\"", "Expected \"x\".", "const", "\"y\""),
                case(
                    "additionalProperties",
                    """{"properties":{"a":{}},"additionalProperties":false}""",
                    """{"a": 1, "foo": 2}""",
                    "Unknown key \"foo\".",
                    "additionalProperties",
                    "\"foo\"",
                ),
                case(
                    "unevaluatedProperties",
                    """{"${'$'}schema":"https://json-schema.org/draft/2020-12/schema","properties":{"a":{}},"unevaluatedProperties":false}""",
                    """{"a": 1, "bar": 2}""",
                    "Unknown key \"bar\".",
                    "unevaluatedProperties",
                    "\"bar\"",
                ),
                case("minimum", """{"minimum":5}""", "3", "Expected at least 5.", "minimum", "3"),
                case("maximum", """{"maximum":5}""", "7", "Expected at most 5.", "maximum", "7"),
                case(
                    "exclusiveMinimum",
                    """{"exclusiveMinimum":5}""",
                    "5",
                    "Expected more than 5.",
                    "exclusiveMinimum",
                    "5",
                ),
                case(
                    "exclusiveMaximum",
                    """{"exclusiveMaximum":5}""",
                    "5",
                    "Expected less than 5.",
                    "exclusiveMaximum",
                    "5",
                ),
                case(
                    "minLength",
                    """{"minLength":3}""",
                    "\"ab\"",
                    "Expected at least 3 characters.",
                    "minLength",
                    "\"ab\"",
                ),
                case(
                    "minLength one",
                    """{"minLength":1}""",
                    "\"\"",
                    "Expected at least 1 character.",
                    "minLength",
                    "\"\"",
                ),
                case(
                    "maxLength",
                    """{"maxLength":1}""",
                    "\"ab\"",
                    "Expected at most 1 character.",
                    "maxLength",
                    "\"ab\"",
                ),
                case("minItems", """{"minItems":1}""", "[]", "Expected at least 1 item.", "minItems", "[]"),
                case("maxItems", """{"maxItems":2}""", "[1,2,3]", "Expected at most 2 items.", "maxItems", "[1,2,3]"),
                case(
                    "minProperties",
                    """{"minProperties":1}""",
                    "{}",
                    "Expected at least 1 property.",
                    "minProperties",
                    "{}",
                ),
                case(
                    "maxProperties",
                    """{"maxProperties":0}""",
                    "{\"a\":1}",
                    "Expected at most 0 properties.",
                    "maxProperties",
                    "{\"a\":1}",
                ),
                case(
                    "pattern",
                    """{"pattern":"^a"}""",
                    "\"b\"",
                    "Does not match the pattern \"^a\".",
                    "pattern",
                    "\"b\"",
                ),
            )

        private fun case(
            name: String,
            schema: String,
            text: String,
            message: String,
            keyword: String,
            underlined: String,
        ): Arguments = Arguments.of(name, schema, text, message, keyword, underlined)
    }
}
