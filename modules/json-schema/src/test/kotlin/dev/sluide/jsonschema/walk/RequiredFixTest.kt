package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.RequiredFix
import dev.sluide.jsonschema.SchemaEdit
import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonTrees
import dev.sluide.jsonyaml.PathSegment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The "Add required keys" edits in JSON and YAML layouts; the tests apply them and compare the text. */
class RequiredFixTest {
    private val schema =
        j(
            """{'properties':{'a':{'type':'string'},'n':{'type':'integer'},'f':{'type':'number'},'b':{'type':'boolean'},
            'o':{'type':'object'},'l':{'type':'array'},'z':{'type':'null'},'d':{'default':'x'},'dn':{'default':3},
            'e':{'enum':['p','q']},'u':{},'yes':{'default':'yes'},'od':{'default':{'k':1}},'ob':{'properties':{}},
            'dc':{'default':'p,q'},'we\'ird':{},'x':{'properties':{'a':{'type':'string'}}},'t':{'type':['integer','string']}}}""",
        )

    private fun fix(
        text: String,
        missing: List<String>,
        path: List<PathSegment> = emptyList(),
        yaml: Boolean = false,
        schemaText: String = schema,
    ): String {
        val (store, ref) = FakeSchemas.single(schemaText)
        val doc =
            (if (yaml) JsonTrees.yaml(text) { false } else JsonTrees.json(text, JsonDialect.JSONC) { false })!!.first()
        val edits = RequiredFix.edits(store, ref, text, yaml, doc, path, missing)
        assertSortedAndApart(edits)
        return edits.sortedByDescending { it.start }.fold(text) { acc, e -> acc.replaceRange(e.start, e.end, e.text) }
    }

    private fun edits(
        text: String,
        missing: List<String>,
    ): List<SchemaEdit> {
        val (store, ref) = FakeSchemas.single(schema)
        val doc = JsonTrees.json(text, JsonDialect.JSONC) { false }!!.first()
        return RequiredFix.edits(store, ref, text, false, doc, emptyList(), missing)
    }

    private fun assertSortedAndApart(edits: List<SchemaEdit>) {
        edits.zipWithNext().forEach { (a, b) -> assertTrue(a.end <= b.start, "edits overlap or are unsorted: $edits") }
    }

    private fun key(name: String) = PathSegment.Key(name)

    private fun a(vararg keys: String) = keys.toList()

    // JSON

    @Test
    fun `JSON an empty object becomes multi-line with the key`() {
        assertEquals("{\n  \"a\": \"\"\n}", fix("{}", a("a")))
        assertEquals("{\n  \"a\": \"\"\n}", fix("{ }", a("a")))
        assertEquals("{\n  \"a\": \"\"\n}", fix("{\n}", a("a")))
        assertEquals("{\n  \"a\": \"\",\n  \"n\": 0\n}", fix("{}", a("a", "n")))
    }

    @Test
    fun `JSON an empty nested object is indented one unit from its line`() {
        assertEquals("{\n  \"x\": {\n    \"a\": \"\"\n  }\n}", fix("{\n  \"x\": {}\n}", a("a"), listOf(key("x"))))
        assertEquals("{\n\t\"x\": {\n\t\t\"a\": \"\"\n\t}\n}", fix("{\n\t\"x\": {}\n}", a("a"), listOf(key("x"))))
        assertEquals(
            "{\n  \"l\": [\n    {\n      \"a\": \"\"\n    }\n  ]\n}",
            fix("{\n  \"l\": [\n    {}\n  ]\n}", a("a"), listOf(key("l"), PathSegment.Index(0))),
        )
    }

    @Test
    fun `JSON a multi-line object gets a comma and the member indentation of its members`() {
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\"\n}", fix("{\n  \"k\": 1\n}", a("a")))
        assertEquals("{\n    \"k\": 1,\n    \"a\": \"\"\n}", fix("{\n    \"k\": 1\n}", a("a")))
        assertEquals("{\n\t\"k\": 1,\n\t\"a\": \"\"\n}", fix("{\n\t\"k\": 1\n}", a("a")))
        assertEquals(
            "{\n  \"k\": 1,\n  \"j\": {\n    \"q\": 2,\n    \"a\": \"\"\n  }\n}",
            fix("{\n  \"k\": 1,\n  \"j\": {\n    \"q\": 2\n  }\n}", a("a"), listOf(key("j"))),
        )
    }

    @Test
    fun `JSON a one-line object becomes multi-line`() {
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\"\n}", fix("{\"k\": 1}", a("a")))
        assertEquals(
            "{\n  \"x\": {\n    \"k\": 1,\n    \"a\": \"\"\n  }\n}",
            fix("{\n  \"x\": {\"k\": 1}\n}", a("a"), listOf(key("x"))),
        )
    }

    @Test
    fun `JSON a trailing comma is kept`() {
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\",\n}", fix("{\n  \"k\": 1,\n}", a("a")))
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\",\n  \"n\": 0,\n}", fix("{\n  \"k\": 1,\n}", a("a", "n")))
    }

    @Test
    fun `JSON comments at the end of the object stay where they are`() {
        assertEquals("{\n  \"k\": 1, // note\n  \"a\": \"\"\n}", fix("{\n  \"k\": 1 // note\n}", a("a")))
        assertEquals("{\n  \"k\": 1, // note\n  \"a\": \"\",\n}", fix("{\n  \"k\": 1, // note\n}", a("a")))
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\"\n  // end\n}", fix("{\n  \"k\": 1\n  // end\n}", a("a")))
        assertEquals("{\n  \"k\": 1, /* c */\n  \"a\": \"\"\n}", fix("{\n  \"k\": 1 /* c */\n}", a("a")))
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\" /* c */\n}", fix("{\"k\": 1 /* c */}", a("a")))
        assertEquals("{ // c\n  \"a\": \"\"\n}", fix("{ // c\n}", a("a")))
    }

    @Test
    fun `JSON CRLF text gets CRLF line breaks`() {
        assertEquals("{\r\n  \"k\": 1,\r\n  \"a\": \"\"\r\n}", fix("{\r\n  \"k\": 1\r\n}", a("a")))
        assertEquals("{\r\n  \"a\": \"\"\r\n}", fix("{\r\n}", a("a")))
        assertEquals("{\r\n  \"k\": 1,\r\n  \"a\": \"\"\r\n}\r\n", fix("{\"k\": 1}\r\n", a("a")))
    }

    @Test
    fun `placeholders are the default, the first enum value or a value of the type`() {
        val keys = a("d", "dn", "e", "a", "n", "f", "b", "o", "l", "z", "u", "yes", "od", "ob", "t", "unknown")
        val expected =
            "{\n  \"d\": \"x\",\n  \"dn\": 3,\n  \"e\": \"p\",\n  \"a\": \"\",\n  \"n\": 0,\n" +
                "  \"f\": 0,\n  \"b\": false,\n" +
                "  \"o\": {},\n  \"l\": [],\n  \"z\": null,\n  \"u\": \"\",\n" +
                "  \"yes\": \"yes\",\n  \"od\": {\"k\":1},\n" +
                "  \"ob\": {},\n  \"t\": 0,\n  \"unknown\": \"\"\n}"
        assertEquals(expected, fix("{}", keys))
    }

    @Test
    fun `a key is written with JSON escapes and a key that is there already is skipped`() {
        assertEquals("{\n  \"we\\\"ird\": \"\"\n}", fix("{}", a("we\"ird")))
        assertEquals("{\"a\": 1}", fix("{\"a\": 1}", a("a")))
        assertEquals("{\n  \"a\": 1,\n  \"n\": 0\n}", fix("{\"a\": 1}", a("a", "n")))
    }

    @Test
    fun `nothing is edited when the path is no object or there is no missing key`() {
        assertEquals("{\"a\": 1}", fix("{\"a\": 1}", a("n"), listOf(key("a"))))
        assertEquals("{\"a\": 1}", fix("{\"a\": 1}", a("n"), listOf(key("zz"))))
        assertEquals("{\"a\": 1}", fix("{\"a\": 1}", emptyList()))
        assertEquals("", fix("", a("n")))
    }

    @Test
    fun `the placeholder comes from the schema of the object at the path`() {
        assertEquals("{\n  \"x\": {\n    \"a\": \"\"\n  }\n}", fix("{\n  \"x\": {}\n}", a("a"), listOf(key("x"))))
        assertEquals("{\n  \"x\": {\n    \"n\": \"\"\n  }\n}", fix("{\n  \"x\": {}\n}", a("n"), listOf(key("x"))))
    }

    // YAML

    @Test
    fun `YAML a block mapping gets the key after its last member`() {
        assertEquals("k: 1\na: \"\"\n", fix("k: 1\n", a("a"), yaml = true))
        assertEquals("k: 1\na: \"\"", fix("k: 1", a("a"), yaml = true))
        assertEquals("k: 1\na: \"\"\nn: 0\n", fix("k: 1\n", a("a", "n"), yaml = true))
    }

    @Test
    fun `YAML nested mappings use the indentation of their members`() {
        val text = "jobs:\n  build:\n    name: x\n  other:\n    name: y\n"
        val path = listOf(key("jobs"), key("build"))
        assertEquals(
            "jobs:\n  build:\n    name: x\n    a: \"\"\n  other:\n    name: y\n",
            fix(text, a("a"), path, true),
        )
        assertEquals("a:\n  b:\n    c: 1\nz: null\n", fix("a:\n  b:\n    c: 1\n", a("z"), yaml = true))
        assertEquals("a:\n    b: 1\n    z: \"\"\n", fix("a:\n    b: 1\n", a("z"), listOf(key("a")), true))
    }

    @Test
    fun `YAML a mapping in a sequence item is indented by its key column`() {
        assertEquals("- k: 1\n  a: \"\"\n- k: 2\n", fix("- k: 1\n- k: 2\n", a("a"), listOf(PathSegment.Index(0)), true))
        assertEquals(
            "l:\n  - k: 1\n    a: \"\"\n",
            fix("l:\n  - k: 1\n", a("a"), listOf(key("l"), PathSegment.Index(0)), true),
        )
    }

    @Test
    fun `YAML a trailing comment stays on its line and the key goes below it`() {
        assertEquals("k: 1 # note\na: \"\"\n", fix("k: 1 # note\n", a("a"), yaml = true))
        assertEquals("k:\n  - 1 # note\na: \"\"\n", fix("k:\n  - 1 # note\n", a("a"), yaml = true))
    }

    @Test
    fun `YAML a last member that is a block scalar or a multi-line flow keeps its text`() {
        assertEquals("k: |\n  text\na: \"\"\n", fix("k: |\n  text\n", a("a"), yaml = true))
        assertEquals("k: [1,\n  2]\na: \"\"\n", fix("k: [1,\n  2]\n", a("a"), yaml = true))
    }

    @Test
    fun `YAML CRLF text gets CRLF line breaks`() {
        assertEquals("k: 1\r\na: \"\"\r\nn: 0\r\n", fix("k: 1\r\n", a("a", "n"), yaml = true))
    }

    @Test
    fun `YAML a flow mapping gets the keys inside the braces`() {
        assertEquals("{k: 1, a: \"\"}", fix("{k: 1}", a("a"), yaml = true))
        assertEquals("{k: 1, a: \"\", n: 0}", fix("{k: 1}", a("a", "n"), yaml = true))
        assertEquals("{a: \"\"}", fix("{}", a("a"), yaml = true))
        assertEquals("{a: \"\", n: 0}", fix("{ }", a("a", "n"), yaml = true))
        assertEquals("{k: 1, a: \"\",}", fix("{k: 1,}", a("a"), yaml = true))
        assertEquals("{k: 1, a: \"\", n: 0,}", fix("{k: 1,}", a("a", "n"), yaml = true))
        assertEquals("j: {k: 1, a: \"\"}\n", fix("j: {k: 1}\n", a("a"), listOf(key("j")), true))
    }

    @Test
    fun `YAML placeholders and keys are written as YAML`() {
        val keys = a("d", "dn", "e", "yes", "od", "o", "l", "z", "b", "n", "we\"ird", "a: b")
        val expected =
            "k: 1\nd: x\ndn: 3\ne: p\nyes: \"yes\"\nod: {\"k\":1}\no: {}\nl: []\nz: null\nb: false\nn: 0\n" +
                "we\"ird: \"\"\n\"a: b\": \"\"\n"
        assertEquals(expected, fix("k: 1\n", keys, yaml = true))
    }

    @Test
    fun `YAML nothing is edited for a scalar, a missing path or an empty value`() {
        assertEquals("k: 1\n", fix("k: 1\n", a("n"), listOf(key("k")), true))
        assertEquals("k:\n", fix("k:\n", a("n"), listOf(key("k")), true))
        assertEquals("k: 1\n", fix("k: 1\n", a("n"), listOf(key("zz")), true))
        assertEquals("k: 1\n", fix("k: 1\n", a("k"), yaml = true))
    }

    @Test
    fun `YAML the second document of a stream is edited at its own offsets`() {
        val (store, ref) = FakeSchemas.single(schema)
        val text = "a: 1\n---\nk: 2\n"
        val doc = JsonTrees.yaml(text) { false }!![1]
        val edits = RequiredFix.edits(store, ref, text, true, doc, emptyList(), a("n"))
        assertEquals("a: 1\n---\nk: 2\nn: 0\n", edits.fold(text) { acc, e -> acc.replaceRange(e.start, e.end, e.text) })
    }

    @Test
    fun `a path that does not fit the document gives no edits`() {
        val text = "{\"l\": [{\"a\": 1}, {\"b\": 2}], \"o\": {\"c\": 3}}"
        // a key into an array, an index into an object, an index past the end
        assertEquals(text, fix(text, a("n"), listOf(key("l"), key("a"))))
        assertEquals(text, fix(text, a("n"), listOf(key("o"), PathSegment.Index(0))))
        assertEquals(text, fix(text, a("n"), listOf(key("l"), PathSegment.Index(5))))
        // the second item is the one that gets the key
        val expected = "{\"l\": [{\"a\": 1}, {\n  \"b\": 2,\n  \"n\": \"\"\n}], \"o\": {\"c\": 3}}"
        assertEquals(expected, fix(text, a("n"), listOf(key("l"), PathSegment.Index(1))))
    }

    @Test
    fun `a schema that is not available gives no edits`() {
        val (store, _) = FakeSchemas.single("{}")
        val doc = JsonTrees.json("{}", JsonDialect.JSONC) { false }!!.single()
        val none = FakeSchemas.ref("https://x.test/none.json")
        assertEquals(emptyList<SchemaEdit>(), RequiredFix.edits(store, none, "{}", false, doc, emptyList(), a("a")))
    }

    @Test
    fun `JSON a text that starts with a line break and block comments around the last member`() {
        assertEquals("\n{\n  \"a\": \"\"\n}", fix("\n{}", a("a")))
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\" /* a\n b */\n}", fix("{\n  \"k\": 1 /* a\n b */\n}", a("a")))
        assertEquals(
            "{\n  \"k\": 1, /* a */ /* b */\n  \"a\": \"\"\n}",
            fix("{\n  \"k\": 1 /* a */ /* b */\n}", a("a")),
        )
        assertEquals("{\n  \"k\": 1, \t // c\n  \"a\": \"\"\n}", fix("{\n  \"k\": 1 \t // c\n}", a("a")))
        assertEquals("{\n  \"a\": \"\" /* c */ \n}", fix("{ /* c */ }", a("a")))
    }

    @Test
    fun `JSON a comma inside a comment is not the trailing comma and one after a comment is`() {
        assertEquals("{\n  \"k\": 1, // x, y\n  \"a\": \"\"\n}", fix("{\n  \"k\": 1 // x, y\n}", a("a")))
        assertEquals("{\n  \"k\": 1, /* , */\n  \"a\": \"\"\n}", fix("{\n  \"k\": 1 /* , */\n}", a("a")))
        assertEquals("{\n  \"k\": 1 /* c */,\n  \"a\": \"\",\n}", fix("{\n  \"k\": 1 /* c */,\n}", a("a")))
        assertEquals("{\n  \"k\": 1 // a,b\n  ,\n  \"a\": \"\",\n}", fix("{\n  \"k\": 1 // a,b\n  ,\n}", a("a")))
    }

    @Test
    fun `YAML a flow mapping among others ignores the commas after it`() {
        assertEquals("[{k: 1, a: \"\"}, {k: 2}]", fix("[{k: 1}, {k: 2}]", a("a"), listOf(PathSegment.Index(0)), true))
        assertEquals("[{k: 1}, {k: 2, a: \"\"}]", fix("[{k: 1}, {k: 2}]", a("a"), listOf(PathSegment.Index(1)), true))
    }

    @Test
    fun `YAML a block scalar with kept line breaks keeps its text`() {
        assertEquals("k: |+\n  text\n\na: \"\"\n", fix("k: |+\n  text\n\n", a("a"), yaml = true))
        assertEquals("k: >+\n  text\n\n\na: \"\"\n", fix("k: >+\n  text\n\n\n", a("a"), yaml = true))
        assertEquals("k: |+\n  text\na: \"\"\n", fix("k: |+\n  text\n", a("a"), yaml = true))
        assertEquals("k: |+\n  text\na: \"\"", fix("k: |+\n  text", a("a"), yaml = true))
        // a clipped scalar does not keep them: the key goes right below its text
        assertEquals("k: |\n  text\na: \"\"\n\n", fix("k: |\n  text\n\n", a("a"), yaml = true))
        assertEquals("k: >\n  text\na: \"\"\n\n", fix("k: >\n  text\n\n", a("a"), yaml = true))
        assertEquals("k: x+\na: \"\"\n\n", fix("k: x+\n\n", a("a"), yaml = true))
    }

    @Test
    fun `JSON the member indentation is the one of the last member and members on the brace line move down`() {
        assertEquals(
            "{\n    \"a\": 1,\n  \"q\": 2,\n  \"n\": 0\n}",
            fix("{\n    \"a\": 1,\n  \"q\": 2\n}", a("n")),
        )
        assertEquals("{\n \"a\": 1,\n \"q\": 2,\n \"n\": 0\n}", fix("{\"a\": 1,\n \"q\": 2\n}", a("n")))
        // a comment between the brace and the first member is not touched
        assertEquals("{ /* c */ \"a\": 1,\n  \"n\": 0\n}", fix("{ /* c */ \"a\": 1}", a("n")))
    }

    @Test
    fun `JSON a comment that looks like it ends early and a nested object before a comment`() {
        assertEquals("{\n  \"a\": 1, /*/ , */\n  \"n\": 0\n}", fix("{\n  \"a\": 1 /*/ , */\n}", a("n")))
        assertEquals(
            "{\"o\": {\n  \"a\": 1,\n  \"n\": \"\"\n} /* c */}",
            fix("{\"o\": {\"a\": 1} /* c */}", a("n"), listOf(key("o"))),
        )
    }

    @Test
    fun `JSON an empty object with a blank line or a line break`() {
        assertEquals(listOf(SchemaEdit(1, 1, "\n  \"a\": \"\"")), edits("{\n}", a("a")))
        assertEquals("{\n  \"a\": \"\"\n\n}", fix("{\n\n}", a("a")))
    }

    @Test
    fun `YAML an empty flow mapping that is not at the start`() {
        assertEquals("j: {a: \"\"}\n", fix("j: {}\n", a("a"), listOf(key("j")), true))
    }

    @Test
    fun `YAML a block scalar with kept line breaks below the first line or inside a nested mapping`() {
        assertEquals("a: 1\nk: |+\n  text\n\nn: 0\n", fix("a: 1\nk: |+\n  text\n\n", a("n"), yaml = true))
        assertEquals(
            "o:\n  k: |+\n    text\n\n  n: \"\"\nz: 1\n",
            fix("o:\n  k: |+\n    text\n\nz: 1\n", a("n"), listOf(key("o")), true),
        )
    }

    @Test
    fun `YAML an implicit pair in a flow sequence gets no edits`() {
        assertEquals("l: [a: 1]\n", fix("l: [a: 1]\n", a("n"), listOf(key("l"), PathSegment.Index(0)), true))
        assertEquals("[a: 1, b: 2]", fix("[a: 1, b: 2]", a("n"), listOf(PathSegment.Index(1)), true))
        // a block mapping in a sequence item and a flow mapping in a sequence are fine
        assertEquals("- a: 1\n  n: \"\"\n", fix("- a: 1\n", a("n"), listOf(PathSegment.Index(0)), true))
        assertEquals(
            "- - a: 1\n    n: \"\"\n",
            fix("- - a: 1\n", a("n"), listOf(PathSegment.Index(0), PathSegment.Index(0)), true),
        )
    }

    @Test
    fun `YAML a placeholder with a flow indicator is quoted in a flow mapping only`() {
        assertEquals("{k: 1, dc: \"p,q\"}", fix("{k: 1}", a("dc"), yaml = true))
        assertEquals("{dc: \"p,q\"}", fix("{}", a("dc"), yaml = true))
        assertEquals("k: 1\ndc: p,q\n", fix("k: 1\n", a("dc"), yaml = true))
    }

    @Test
    fun `the placeholder comes from the branch the document selects`() {
        val branches =
            j(
                """{'oneOf':[{'properties':{'kind':{'const':'a'},'x':{'default':'A'}}},
                {'properties':{'kind':{'const':'b'},'x':{'default':'B'}}}]}""",
            )
        assertEquals(
            "{\n  \"kind\":\"b\",\n  \"x\": \"B\"\n}",
            fix("{\"kind\":\"b\"}", a("x"), schemaText = branches),
        )
    }

    @Test
    fun `JSON a block comment after the object or one that spans lines is not the rest of the line`() {
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\"\n} /* c */", fix("{\"k\": 1} /* c */", a("a")))
        assertEquals("{\n  \"k\": 1,\n  \"a\": \"\" /*\n*/\n}", fix("{\n  \"k\": 1 /*\n*/\n}", a("a")))
    }

    @Test
    fun `YAML only a block scalar that keeps its breaks has the new key moved below its blank lines`() {
        assertEquals(
            "a+: 1\nk: |\n  text\nn: 0\n\n",
            fix("a+: 1\nk: |\n  text\n\n", a("n"), yaml = true),
        )
    }

    @Test
    fun `JSON a one-line object with several members puts every member on its own line`() {
        assertEquals(
            "{\n  \"k\": 1,\n  \"j\": 2,\n  \"n\": 0\n}",
            fix("{\"k\": 1, \"j\": 2}", a("n")),
        )
        assertEquals(
            "{\n  \"k\":1,\n  \"j\": 2,\n  \"i\": 3,\n  \"n\": 0\n}",
            fix("{\"k\":1 ,\t\"j\": 2,\"i\": 3}", a("n")),
        )
        // a gap with a comment is left as it is
        assertEquals(
            "{\n  \"k\": 1, /* c */ \"j\": 2,\n  \"n\": 0\n}",
            fix("{\"k\": 1, /* c */ \"j\": 2}", a("n")),
        )
        // members that stand on lines of their own keep their lines, blank lines and indentation
        assertEquals(
            "{\n \"a\": 1,\n\n    \"b\": 2,\n  \"q\": 3,\n  \"n\": 0\n}",
            fix("{\n \"a\": 1,\n\n    \"b\": 2,\n  \"q\": 3\n}", a("n")),
        )
        assertEquals(
            "{\n  \"k\": 1,\n  \"j\": 2,\n  \"n\": 0\n}",
            fix("{\n  \"k\": 1,\n  \"j\": 2\n}", a("n")),
        )
    }

    @Test
    fun `JSON a line comment after the last of several members does not hide that no comma follows it`() {
        assertEquals(
            "{\n  \"k\": 1,\n  \"j\": 2, // c\n  \"n\": 0\n}",
            fix("{\"k\": 1, \"j\": 2 // c\n}", a("n")),
        )
    }
}
