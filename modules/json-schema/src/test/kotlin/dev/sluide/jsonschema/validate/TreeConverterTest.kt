package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.validate.SchemaFixtures.json
import dev.sluide.jsonschema.validate.SchemaFixtures.yaml
import dev.sluide.jsonyaml.JsonArray
import dev.sluide.jsonyaml.JsonScalar
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.ScalarKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigInteger

/** What the library is given for a tree: node types, the places that cannot be judged, depth without recursion. */
class TreeConverterTest {
    private fun convert(text: String) = TreeConverter.convert(json(text).root!!)

    private fun scalar(
        kind: ScalarKind,
        text: String,
    ) = TreeConverter.convert(JsonScalar(0, text.length, kind, text))

    @Test
    fun `objects and arrays keep their members in order`() {
        val tree = convert("""{"b": [1, {"c": null}], "a": "x"}""")

        assertEquals("""{"b":[1,{"c":null}],"a":"x"}""", tree.node.toString())
        assertTrue(tree.unknown.isEmpty())
    }

    @Test
    fun `an array keeps its items in order`() {
        assertEquals("[3,1,2]", convert("[3, 1, 2]").node.toString())
    }

    @Test
    fun `of two members with one name the last one counts`() {
        assertEquals("""{"a":2}""", convert("""{"a": 1, "a": 2}""").node.toString())
    }

    @Test
    fun `a string stays a string, however much it looks like something else`() {
        val node = convert(""""true"""").node

        assertTrue(node.isString)
        assertEquals("true", node.stringValue())
    }

    @Test
    fun `booleans are read in any case`() {
        assertTrue(scalar(ScalarKind.BOOLEAN, "true").node.booleanValue())
        assertTrue(scalar(ScalarKind.BOOLEAN, "True").node.booleanValue())
        assertFalse(scalar(ScalarKind.BOOLEAN, "false").node.booleanValue())
        assertFalse(scalar(ScalarKind.BOOLEAN, "FALSE").node.booleanValue())
    }

    @Test
    fun `null is a null node`() {
        assertTrue(scalar(ScalarKind.NULL, "~").node.isNull)
    }

    @Test
    fun `integers in decimal, hex and octal, with a sign and as big as written`() {
        assertEquals(BigInteger.valueOf(42), scalar(ScalarKind.INTEGER, "42").node.bigIntegerValue())
        assertEquals(BigInteger.valueOf(-7), scalar(ScalarKind.INTEGER, "-7").node.bigIntegerValue())
        assertEquals(BigInteger.valueOf(5), scalar(ScalarKind.INTEGER, "+5").node.bigIntegerValue())
        assertEquals(BigInteger.valueOf(31), scalar(ScalarKind.INTEGER, "0x1F").node.bigIntegerValue())
        assertEquals(BigInteger.valueOf(15), scalar(ScalarKind.INTEGER, "0o17").node.bigIntegerValue())
        val big = "123456789012345678901234567890"
        assertEquals(BigInteger(big), scalar(ScalarKind.INTEGER, big).node.bigIntegerValue())
        assertTrue(scalar(ScalarKind.INTEGER, "42").node.isIntegralNumber)
    }

    @Test
    fun `numbers keep their digits`() {
        assertEquals("1.50", scalar(ScalarKind.NUMBER, "1.50").node.decimalValue().toPlainString())
        assertEquals("-0.25", scalar(ScalarKind.NUMBER, "-0.25").node.decimalValue().toPlainString())
        assertEquals(
            "1000",
            scalar(ScalarKind.NUMBER, "1e3")
                .node
                .decimalValue()
                .toBigInteger()
                .toString(),
        )
        assertFalse(scalar(ScalarKind.NUMBER, "1.5").node.isIntegralNumber)
    }

    @Test
    fun `an alias, a number nobody can read and a broken integer are places that cannot be judged`() {
        for ((kind, text) in listOf(
            ScalarKind.ALIAS to "x",
            ScalarKind.NUMBER to ".inf",
            ScalarKind.NUMBER to ".nan",
            ScalarKind.INTEGER to "0xZZ",
            ScalarKind.INTEGER to "0o9",
            ScalarKind.INTEGER to "12ab",
        )) {
            val tree = scalar(kind, text)

            assertTrue(tree.node.isNull, "$kind $text")
            assertEquals(setOf(emptyList<String>()), tree.unknown, "$kind $text")
        }
    }

    @Test
    fun `an unreadable value is named by the steps from the root`() {
        val doc = yaml("a: &x 1\nb:\n  - 1\n  - c: *x\n  - [*x]\n").single()

        val tree = TreeConverter.convert(doc.root!!)

        assertEquals(setOf(listOf("b", "1", "c"), listOf("b", "2", "0")), tree.unknown)
        assertEquals("""{"a":1,"b":[1,{"c":null},[null]]}""", tree.node.toString())
    }

    @Test
    fun `a name that holds a dot or a slash is one step`() {
        val tree = convert("""{"a/b": {"c.d": 1}}""")

        assertTrue(tree.unknown.isEmpty())
        assertEquals("""{"a/b":{"c.d":1}}""", tree.node.toString())
    }

    @Test
    fun `a tree 100000 levels deep converts without recursion`() {
        var value: JsonValue = JsonScalar(0, 1, ScalarKind.INTEGER, "1")
        repeat(100_000) { value = JsonArray(0, 1, listOf(value)) }

        val tree = TreeConverter.convert(value)

        var depth = 0
        var node = tree.node
        while (node.isArray) {
            node = node.get(0)
            depth++
        }
        assertEquals(100_000, depth)
        assertTrue(node.isIntegralNumber)
    }
}
