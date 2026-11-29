package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.validate.SchemaFixtures.json
import dev.sluide.jsonyaml.PathSegment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.JsonNodeFactory

/** Ranges and paths of findings, and the messages of errors that lack what our wording needs. */
class FindingMapperTest {
    private val factory = JsonNodeFactory.instance

    private fun err(
        loc: List<String>,
        keyword: String,
        property: String? = null,
        library: String = "library says",
    ) = RawError(loc, emptyList(), keyword, property, { library }, null, null)

    private fun map(
        text: String,
        vararg errors: RawError,
    ): List<SchemaFinding> = FindingMapper(json(text).root!!).map(errors.toList())

    private fun underlined(
        text: String,
        findings: List<SchemaFinding>,
    ) = findings.map { text.substring(it.start, it.end) }

    @Test
    fun `an error steps through objects by name and arrays by index`() {
        val text = """{"a": [10, {"b": 20}]}"""

        val found = map(text, err(listOf("a", "1", "b"), "type"))

        assertEquals(listOf("20"), underlined(text, found))
        assertEquals(listOf(PathSegment.Key("a"), PathSegment.Index(1), PathSegment.Key("b")), found.single().path)
    }

    @Test
    fun `of two members with one name the last is the place`() {
        val text = """{"a": 1, "a": 2}"""

        assertEquals(listOf("2"), underlined(text, map(text, err(listOf("a"), "type"))))
    }

    @Test
    fun `a place the tree does not have drops the error`() {
        val text = """{"a": [1], "s": "x"}"""

        assertEquals(emptyList<SchemaFinding>(), map(text, err(listOf("b"), "type")))
        assertEquals(emptyList<SchemaFinding>(), map(text, err(listOf("a", "5"), "type")))
        assertEquals(emptyList<SchemaFinding>(), map(text, err(listOf("a", "x"), "type")))
        assertEquals(emptyList<SchemaFinding>(), map(text, err(listOf("s", "0"), "type")))
        assertEquals(emptyList<SchemaFinding>(), map(text, err(listOf("b"), "required", property = "k")))
    }

    @Test
    fun `an unknown key is underlined at its name, or at its object when the object has no such member`() {
        val text = """{"a": 1, "foo": 2}"""

        val named = map(text, err(emptyList(), "additionalProperties", property = "foo"))
        val missing = map(text, err(emptyList(), "additionalProperties", property = "nope"))
        val unnamed = map(text, err(emptyList(), "unevaluatedProperties"))

        assertEquals(listOf("\"foo\""), underlined(text, named))
        assertEquals(listOf(text), underlined(text, missing))
        assertEquals(listOf(text), underlined(text, unnamed))
    }

    @Test
    fun `an unknown key in the middle of an object is found by its name`() {
        val text = """{"a": 1, "foo": 2, "b": 3}"""

        val found = map(text, err(emptyList(), "additionalProperties", property = "foo"))

        assertEquals(listOf("\"foo\""), underlined(text, found))
    }

    @Test
    fun `a key is only looked for in an object`() {
        val text = "[1]"

        assertEquals(
            listOf(text),
            underlined(text, map(text, err(emptyList(), "additionalProperties", property = "foo"))),
        )
    }

    @Test
    fun `another keyword with a property underlines its value, not a member`() {
        val text = """{"a": 1}"""

        val found = map(text, err(emptyList(), "dependencies", property = "a"))

        assertEquals(listOf(text), underlined(text, found))
    }

    @Test
    fun `a required error without a name is an ordinary finding with the library's message`() {
        val text = """{"a": 1}"""

        val found = map(text, err(emptyList(), "required", library = "no name"))

        assertEquals(listOf("No name."), found.map { it.message })
        assertEquals(listOf(text), underlined(text, found))
        assertEquals(listOf(null), found.map { it.missing })
    }

    @Test
    fun `missing names of one object come once each, in the order met`() {
        val text = """{"a": 1}"""

        val found =
            map(
                text,
                err(emptyList(), "required", property = "z"),
                err(emptyList(), "required", property = "b"),
                err(emptyList(), "required", property = "z"),
            )

        assertEquals(listOf(listOf("z", "b")), found.map { it.missing })
        assertEquals(listOf("Missing required keys: \"z\", \"b\"."), found.map { it.message })
    }

    @Test
    fun `missing names of two objects are two findings, each at its object`() {
        val text = """{"a": {}, "b": {}}"""

        val found =
            map(
                text,
                err(listOf("b"), "required", property = "x"),
                err(listOf("a"), "required", property = "y"),
            )

        assertEquals(listOf(listOf("y"), listOf("x")), found.sortedBy { it.start }.map { it.missing })
        assertEquals(listOf(listOf("b"), listOf("a")).map { it.map(PathSegment::Key) }, found.map { it.path })
    }

    @Test
    fun `a library message gets a capital and a period, and is cut with an ellipsis to fit 200 characters`() {
        assertEquals(
            "X" + "x".repeat(198) + ".",
            Messages.of(err(emptyList(), "multipleOf", library = "x".repeat(199))),
        )
        assertEquals(
            "X" + "x".repeat(197) + "…",
            Messages.of(err(emptyList(), "multipleOf", library = "x".repeat(200))),
        )
    }

    @Test
    fun `a library message that ends in a period or an ellipsis gets no second one, an empty one gets a period`() {
        assertEquals("Done already.", Messages.of(err(emptyList(), "multipleOf", library = "done already.")))
        assertEquals("Cut…", Messages.of(err(emptyList(), "multipleOf", library = "cut…")))
        assertEquals(".", Messages.of(err(emptyList(), "multipleOf", library = "")))
    }

    @Test
    fun `a pattern of exactly 100 characters is shown whole, one more is cut`() {
        fun pattern(length: Int) =
            RawError(emptyList(), emptyList(), "pattern", null, { "" }, factory.stringNode("p".repeat(length)), null)

        assertEquals("Does not match the pattern \"" + "p".repeat(100) + "\".", Messages.of(pattern(100)))
        assertEquals("Does not match the pattern \"" + "p".repeat(100) + "…\".", Messages.of(pattern(101)))
    }

    @Test
    fun `a pattern that is no string and a type that is no name use the library's message`() {
        val notText = RawError(emptyList(), emptyList(), "pattern", null, { "lib" }, factory.numberNode(1), null)
        val noNames =
            RawError(emptyList(), emptyList(), "type", null, { "lib" }, factory.arrayNode(), factory.stringNode("x"))
        val noFound = RawError(emptyList(), emptyList(), "type", null, { "lib" }, factory.stringNode("string"), null)
        val noSchema = RawError(emptyList(), emptyList(), "minimum", null, { "lib" }, null, null)

        assertEquals(
            listOf("Lib.", "Lib.", "Lib.", "Lib."),
            listOf(notText, noNames, noFound, noSchema).map(Messages::of),
        )
    }

    @Test
    fun `an unknown-key error without a key uses the library's message`() {
        assertEquals("Library says.", Messages.of(err(emptyList(), "additionalProperties")))
    }

    @Test
    fun `a summary reads the same whatever its keyword`() {
        assertEquals(
            "Does not match any of the allowed forms.",
            Messages.of(RawError.summaryOf(emptyList(), listOf("oneOf"))),
        )
    }

    @Test
    fun `a type error names what was expected and what was found for every kind of value`() {
        fun type(
            expected: String,
            found: tools.jackson.databind.JsonNode,
        ) = Messages.of(
            RawError(emptyList(), emptyList(), "type", null, { "" }, factory.stringNode(expected), found),
        )

        assertEquals("Expected a string, found an object.", type("string", factory.objectNode()))
        assertEquals("Expected a number, found an array.", type("number", factory.arrayNode()))
        assertEquals("Expected an integer, found a string.", type("integer", factory.stringNode("s")))
        assertEquals("Expected a boolean, found a boolean.", type("boolean", factory.booleanNode(true)))
        assertEquals("Expected an object, found null.", type("object", factory.nullNode()))
        assertEquals("Expected an array, found an integer.", type("array", factory.numberNode(1)))
        assertEquals("Expected null, found a number.", type("null", factory.numberNode(1.5)))
        assertTrue(type("string", factory.stringNode("s")).startsWith("Expected a string, found a string."))
    }
}
