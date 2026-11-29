package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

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

    @Test
    fun `a root scalar is the root`() {
        assertEquals("integer:42@0-2 doc@0-2", dump(yaml("42")))
        assertEquals("string:@0-2 doc@0-2", dump(yaml("''")))
    }

    @Test
    fun `an explicit empty document has no root and starts behind its marker`() {
        assertEquals(JsonDocument(null, 8, 8), yaml("a: 1\n---\n---\nb: 2\n")?.get(1))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["|", ">"])
    fun `a block scalar ends at its last text and starts at its indicator`(indicator: String) {
        val root = root("a: $indicator\n  x\n  y\nb: 1") as? JsonObject
        val scalar = root?.members?.first()?.value
        assertEquals("3-12", scalar?.let { "${it.start}-${it.end}" })
        assertEquals(
            "integer:1@16-17",
            (root?.members?.get(1)?.value as? JsonScalar)?.let {
                "${it.kind.name.lowercase()}:${it.text}@${it.start}-${it.end}"
            },
        )
    }

    @Test
    fun `an empty value is an empty range`() {
        val value = ((root("a: \nb: 1") as? JsonObject)?.members?.first()?.value as? JsonScalar)
        assertEquals(true, value != null && value.start == value.end && value.start >= 2)
    }

    @Test
    fun `a flow mapping without braces in a sequence ends at its last value`() {
        assertEquals("[{a@1-2: integer:1@4-5}@1-5, string:b@7-8]@0-9 doc@0-9", dump(yaml("[a: 1, b]")))
    }

    @Test
    fun `names nested collection keys by their whole source text`() {
        val members = (root("? [[a], b]\n: 1\n? {x: [y]}\n: 2\n") as? JsonObject)?.members
        assertEquals(listOf("[[a], b]", "{x: [y]}"), members?.map { it.key })
        assertEquals(listOf("1", "2"), members?.map { (it.value as JsonScalar).text })
    }

    @Test
    fun `an alias inside a collection key is part of the key`() {
        val members = (root("&x a: 1\n? [*x]\n: 2\n") as? JsonObject)?.members
        assertEquals(listOf("a", "[*x]"), members?.map { it.key })
    }

    @Test
    fun `counts nesting inside a collection key against the depth limit`() {
        assertEquals(emptyList<JsonDocument>(), yaml("? " + "[".repeat(201) + "]".repeat(201) + "\n: 1\n"))
        assertEquals(1, yaml("? " + "[".repeat(150) + "]".repeat(150) + "\n: 1\n")?.size)
    }

    @Test
    fun `asks for cancellation once per 1024 events`() {
        val text = "[" + "1,".repeat(3000) + "1]"
        val events =
            org.yaml.snakeyaml
                .Yaml(YamlChecks.options())
                .parse(java.io.StringReader(text))
                .count()
        var asked = 0
        JsonTrees.yaml(text) {
            asked++
            false
        }
        assertEquals(events / 1024, asked)
    }

    @Test
    fun `aliases inside a collection key add no member`() {
        for (text in listOf("&x a: 1\n&y b: 2\n? [*x, *y]\n: 3\n", "&x a: 1\n&y b: 2\n? {*x : *y}\n: 3\n")) {
            val members = (root(text) as? JsonObject)?.members
            assertEquals(3, members?.size, text)
        }
    }

    @Test
    fun `a member key range leaves out its anchor and tag`() {
        val members = (root("&x a: 1\n!!str b: 2\n? &k [c, d]\n: 3\n") as? JsonObject)?.members
        assertEquals(
            listOf(Triple("a", 3, 4), Triple("b", 14, 15), Triple("[c, d]", 24, 30)),
            members?.map { Triple(it.key, it.keyStart, it.keyEnd) },
        )
    }

    @Test
    fun `a comment between an anchor and a block collection key is not part of the key`() {
        val member = (root("? &x # c\n  - a\n: 1\n") as? JsonObject)?.members?.single()
        assertEquals(Triple("- a", 11, 14), member?.let { Triple(it.key, it.keyStart, it.keyEnd) })
    }

    @Test
    fun `a comment ended by a lone CR is skipped too, and a scalar key behind a comment starts at its text`() {
        val cr = (root("? &x # c\r  - a\r: 1\r") as? JsonObject)?.members?.single()
        assertEquals(Triple("- a", 11, 14), cr?.let { Triple(it.key, it.keyStart, it.keyEnd) })
        val scalar = (root("? &x # c\n  a\n: 1\n") as? JsonObject)?.members?.single()
        assertEquals(Triple("a", 11, 12), scalar?.let { Triple(it.key, it.keyStart, it.keyEnd) })
    }

    @Test
    fun `a key that is only an anchor ends at the end of the text`() {
        val member = (root("? &x") as? JsonObject)?.members?.single()
        assertEquals(Triple("", 4, 4), member?.let { Triple(it.key, it.keyStart, it.keyEnd) })
    }

    @Test
    fun `a scanner error on an escape cut off at the end of the text is a syntax error`() {
        assertEquals(emptyList<JsonDocument>(), yaml("\"\\x"))
        assertEquals(emptyList<JsonDocument>(), yaml("a: 1\nb: \"\\u"))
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
