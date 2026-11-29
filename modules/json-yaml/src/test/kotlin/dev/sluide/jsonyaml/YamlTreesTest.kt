package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class YamlTreesTest {
    private fun yaml(text: String) = JsonTrees.yaml(text) { false }

    private fun root(text: String) = yaml(text)?.firstOrNull()?.root

    private fun scalars(object_: JsonValue?) = (object_ as? JsonObject)?.members?.map { it.value as JsonScalar }

    /** `kind:text` of the value of `k: <value>`. */
    private fun valueOf(value: String): String {
        val scalar = (root("k: $value") as? JsonObject)?.members?.singleOrNull()?.value as? JsonScalar
        return scalar?.let { "${it.kind.name.lowercase()}:${it.text}" } ?: "no scalar"
    }

    @ParameterizedTest(name = "[{0}] is {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "true|boolean:true",
            "True|boolean:True",
            "TRUE|boolean:TRUE",
            "false|boolean:false",
            "False|boolean:False",
            "FALSE|boolean:FALSE",
            "null|null:null",
            "Null|null:Null",
            "NULL|null:NULL",
            "~|null:~",
            "0|integer:0",
            "-12|integer:-12",
            "+7|integer:+7",
            "0x1F|integer:0x1F",
            "0o17|integer:0o17",
            "1.5|number:1.5",
            "-.5|number:-.5",
            "1.|number:1.",
            "1e3|number:1e3",
            "2.5E-3|number:2.5E-3",
            ".inf|number:.inf",
            "-.INF|number:-.INF",
            "+.Inf|number:+.Inf",
            ".nan|number:.nan",
            ".NaN|number:.NaN",
            "yes|string:yes",
            "no|string:no",
            "on|string:on",
            "off|string:off",
            "No|string:No",
            "Y|string:Y",
            "0b101|string:0b101",
            "017x|string:017x",
            "1_000|string:1_000",
            "0x|string:0x",
            "1.2.3|string:1.2.3",
            "nULL|string:nULL",
            "-0x1|string:-0x1",
            "hello world|string:hello world",
        ],
    )
    fun `types a plain scalar by the YAML 1_2 core schema`(
        value: String,
        expected: String,
    ) {
        assertEquals(expected, valueOf(value))
    }

    @ParameterizedTest(name = "[{0}] is {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            """"true"|string:true""",
            """"null"|string:null""",
            """!!str 1|string:1""",
            """!!str true|string:true""",
            """!!int "3"|integer:3""",
            """!!float 1|number:1""",
            """!!bool true|boolean:true""",
            """!!null ""|null:""",
            """!custom 1|integer:1""",
            """! 1|string:1""",
        ],
    )
    fun `quoted scalars are strings and a core tag decides the kind`(
        value: String,
        expected: String,
    ) {
        assertEquals(expected, valueOf(value))
    }

    @Test
    fun `an empty value is null and a block scalar is resolved`() {
        assertEquals(
            listOf("null:", "string:x\ny\n", "string:f g\n"),
            scalars(root("a:\nb: |\n  x\n  y\nc: >\n  f\n  g\n"))?.map { "${it.kind.name.lowercase()}:${it.text}" },
        )
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """a: 1|{a@0-1: integer:1@3-4}@0-4 doc@0-4""",
            """a: "x"|{a@0-1: string:x@3-6}@0-6 doc@0-6""",
            """[1, b]|[integer:1@1-2, string:b@4-5]@0-6 doc@0-6""",
            """{a: 1, b: [x]}|{a@1-2: integer:1@4-5, b@7-8: [string:x@11-12]@10-13}@0-14 doc@0-14""",
        ],
    )
    fun `builds values with their ranges`(
        text: String,
        expected: String,
    ) {
        assertEquals(expected, dump(yaml(text)))
    }

    @Test
    fun `builds a block sequence with a mapping item`() {
        assertEquals(
            "[string:a@2-3, {b@6-7: integer:2@9-10}@6-10]@0-10 doc@0-10",
            dump(yaml("- a\n- b: 2")),
        )
    }

    @Test
    fun `a single quoted scalar is a string`() {
        assertEquals("string:1", valueOf("'1'"))
    }

    @Test
    fun `builds block mappings and flow sequences with their ranges`() {
        assertEquals(
            "{a@0-1: integer:1@3-4, b@5-6: [string:x@9-10, string:y@12-13]@8-14}@0-14 doc@0-14",
            dump(yaml("a: 1\nb: [x, y]\n")),
        )
    }

    @Test
    fun `gives one document per document with the range of its content`() {
        assertEquals(
            "{a@0-1: integer:1@3-4}@0-4 doc@0-4 | {b@9-10: integer:2@12-13}@9-13 doc@9-13",
            dump(yaml("a: 1\n---\nb: 2\n")),
        )
    }

    @Test
    fun `a document without content has no root`() {
        assertEquals(listOf(true, false, true), yaml("a: 1\n---\n---\nb: 2\n")?.map { it.root != null })
    }

    @ParameterizedTest(name = "[{0}] is one empty document")
    @CsvSource(delimiter = '|', value = ["''", "'# only a comment'"])
    fun `a text without a document gives one empty document`(text: String) {
        assertEquals(listOf(JsonDocument(null, 0, text.length)), yaml(text))
    }

    @Test
    fun `an alias is a scalar named by its anchor and is not expanded`() {
        val members = (root("a: &x [1, 2]\nb: *x\n") as? JsonObject)?.members
        assertEquals(JsonScalar(16, 18, ScalarKind.ALIAS, "x"), members?.get(1)?.value)
        assertEquals(2, (members?.get(0)?.value as? JsonArray)?.items?.size)
    }

    @Test
    fun `an alias key is a member named star name`() {
        val members = (root("&x a: 1\n*x : 2\n") as? JsonObject)?.members
        assertEquals(listOf("a", "*x"), members?.map { it.key })
        assertEquals(8 to 10, members?.get(1)?.let { it.keyStart to it.keyEnd })
    }

    @Test
    fun `merge keys stay members named with two angle brackets`() {
        val d = (root("base: &b {x: 1}\nd:\n  <<: *b\n  y: 2\n") as? JsonObject)?.members?.get(1)?.value as? JsonObject
        assertEquals(listOf("<<", "y"), d?.members?.map { it.key })
        assertEquals(ScalarKind.ALIAS, (d?.members?.get(0)?.value as? JsonScalar)?.kind)
    }

    @Test
    fun `a collection key is a member named by its source text`() {
        val members = (root("? [a, b]\n: 1\n? - c\n  - d\n: 2\n") as? JsonObject)?.members
        val first = members?.get(0)
        assertEquals(Triple("[a, b]", 2, 8), first?.let { Triple(it.key, it.keyStart, it.keyEnd) })
        assertEquals(JsonScalar(11, 12, ScalarKind.INTEGER, "1"), first?.value)
        assertEquals("- c\n  - d", members?.get(1)?.key)
    }

    @ParameterizedTest(name = "[{0}] is a syntax error")
    @CsvSource(delimiter = '|', value = ["'a: [1'", "'a: b: c'", "'a: 1\n b: 2'", "'a: \"x'"])
    fun `a syntax error gives no documents`(text: String) {
        assertEquals(emptyList<JsonDocument>(), yaml(text))
    }

    @Test
    fun `refuses nesting deeper than 200 as the checks do`() {
        assertEquals(emptyList<JsonDocument>(), yaml("[".repeat(201) + "]".repeat(201)))
        assertEquals(1, yaml("[".repeat(200) + "]".repeat(200))?.size)
    }

    @Test
    fun `converts marks to UTF-16 offsets`() {
        assertEquals(
            "{a@0-1: string:\uD83D\uDE00@3-5, b@6-7: integer:1@9-10}@0-10 doc@0-10",
            dump(yaml("a: \uD83D\uDE00\nb: 1")),
        )
    }

    @Test
    fun `returns null when cancelled`() {
        assertNull(JsonTrees.yaml("[" + "1,".repeat(5000) + "1]") { true })
    }
}
