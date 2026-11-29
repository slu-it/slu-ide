package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaHover
import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonDocument
import dev.sluide.jsonyaml.JsonTrees
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Hover Markdown from a schema; the offset is marked with `‸` in the text. */
class SchemaHoverTest {
    private fun hover(
        schema: String,
        marked: String,
        yaml: Boolean = false,
    ): String? {
        val (store, ref) = FakeSchemas.single(schema)
        val offset = marked.indexOf('‸')
        val text = marked.removeRange(offset, offset + 1)
        val doc =
            (if (yaml) JsonTrees.yaml(text) { false } else JsonTrees.json(text, JsonDialect.JSONC) { false })!!.first()
        return SchemaHover.at(store, ref, doc, offset)?.markdown
    }

    private val full =
        j(
            """{'properties':{'name':{'title':'Name','description':'The <b>name</b>.','type':'string','default':'x',
            'enum':['a','b']},'plain':{'type':'integer'},'bare':{}}}""",
        )

    @Test
    fun `a key shows title, description, type, default, allowed values and the schema`() {
        val expected = "**Name**\n\nThe \\<b>name\\</b>.\n\nType: enum\n\nDefault: x\n\nAllowed: a, b\n\nSchema: Fake"
        assertEquals(expected, hover(full, j("""{'na‸me':'a'}""")))
    }

    @Test
    fun `the value of the member gives the same text as its key`() {
        val expected = "**Name**\n\nThe \\<b>name\\</b>.\n\nType: enum\n\nDefault: x\n\nAllowed: a, b\n\nSchema: Fake"
        assertEquals(expected, hover(full, j("""{'name':'‸a'}""")))
        assertEquals(expected, hover(full, "name: ‸a", yaml = true))
        assertEquals(expected, hover(full, "na‸me: a", yaml = true))
    }

    @Test
    fun `the range of a key is its token and the range of a value ends before the comma`() {
        val integer = "**plain**\n\nType: integer\n\nSchema: Fake"
        assertEquals(integer, hover(full, j("""{‸'plain':1}""")))
        assertEquals(integer, hover(full, j("""{'plain':‸1}""")))
        assertNull(hover(full, j("""{'plain':1‸,'zzz':2}""")))
    }

    @Test
    fun `the bold title and key are escaped and a blank or non-text title falls back to the key`() {
        val schema =
            j(
                """{'properties':{'t':{'title':'a*b_c <d> [e] `f` \\g'},'k_1':{'description':'x'},
                'blank':{'title':'  ','description':'x'},'num':{'title':5,'description':'x'},
                'dn':{'type':'integer','default':null}}}""",
            )
        assertEquals("**a\\*b\\_c \\<d\\> \\[e\\] \\`f\\` \\\\g**\n\nSchema: Fake", hover(schema, j("""{'‸t':1}""")))
        assertEquals("**k\\_1**\n\nx\n\nSchema: Fake", hover(schema, j("""{'‸k_1':1}""")))
        assertEquals("**blank**\n\nx\n\nSchema: Fake", hover(schema, j("""{'‸blank':1}""")))
        assertEquals("**num**\n\nx\n\nSchema: Fake", hover(schema, j("""{'‸num':1}""")))
        assertEquals("**dn**\n\nType: integer\n\nSchema: Fake", hover(schema, j("""{'‸dn':1}""")))
    }

    @Test
    fun `the first character of a nested key hovers that key`() {
        val schema = j("""{'properties':{'a':{'description':'A','properties':{'b':{'description':'B'}}}}}""")
        assertEquals("**b**\n\nB\n\nSchema: Fake", hover(schema, "a:\n  ‸b: 1", yaml = true))
        assertEquals("**a**\n\nA\n\nType: object\n\nSchema: Fake", hover(schema, "‸a:\n  b: 1", yaml = true))
    }

    @Test
    fun `the title, description, default and values of a referenced schema document the property`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'#/definitions/t'},'b':{'allOf':[{},{'title':'Second','description':'D2',
                'default':'d','enum':['d','e']}]}},
                'definitions':{'t':{'title':'T','description':'D','default':'x','type':'string'}}}""",
            )
        assertEquals("**T**\n\nD\n\nType: string\n\nDefault: x\n\nSchema: Fake", hover(schema, j("""{'‸a':1}""")))
        assertEquals(
            "**Second**\n\nD2\n\nType: enum\n\nDefault: d\n\nAllowed: d, e\n\nSchema: Fake",
            hover(schema, j("""{'‸b':1}""")),
        )
    }

    @Test
    fun `a document without a value has no hover`() {
        val (store, ref) = FakeSchemas.single(full)
        assertNull(SchemaHover.at(store, ref, JsonDocument(null, 0, 0), 0))
    }

    @Test
    fun `without a title the key name is the bold line and a key that says nothing gives null`() {
        assertEquals("**plain**\n\nType: integer\n\nSchema: Fake", hover(full, j("""{'pl‸ain':1}""")))
        assertNull(hover(full, j("""{'ba‸re':1}""")))
        assertNull(hover(full, j("""{'un‸known':1}""")))
    }

    @Test
    fun `at most 20 allowed values are listed and the rest is marked`() {
        val values = (1..25).joinToString(",") { "'v$it'" }
        val schema = j("""{'properties':{'e':{'enum':[$values]}}}""")
        val shown = (1..20).joinToString(", ") { "v$it" }
        assertEquals("**e**\n\nType: enum\n\nAllowed: $shown, …\n\nSchema: Fake", hover(schema, j("""{'‸e':'v1'}""")))
        val exact = j("""{'properties':{'e':{'enum':[${(1..20).joinToString(",") { "'v$it'" }}]}}}""")
        assertEquals("**e**\n\nType: enum\n\nAllowed: $shown\n\nSchema: Fake", hover(exact, j("""{'‸e':'v1'}""")))
    }

    @Test
    fun `defaults that are numbers, booleans or containers are written as JSON`() {
        val schema = j("""{'properties':{'n':{'default':5},'o':{'default':{'a':[1,'b']}},'t':{'default':true}}}""")
        assertEquals("**n**\n\nDefault: 5\n\nSchema: Fake", hover(schema, j("""{'‸n':1}""")))
        assertEquals("**o**\n\nDefault: {\"a\":[1,\"b\"]}\n\nSchema: Fake", hover(schema, j("""{'‸o':1}""")))
        assertEquals("**t**\n\nDefault: true\n\nSchema: Fake", hover(schema, j("""{'‸t':1}""")))
    }

    @Test
    fun `nested keys and array items are found by their path`() {
        val schema =
            j(
                """{'properties':{'list':{'items':{'properties':{'id':{'description':'The id.'}}}},
                'obj':{'properties':{'inner':{'description':'Inner.'}}}}}""",
            )
        assertEquals("**id**\n\nThe id.\n\nSchema: Fake", hover(schema, j("""{'list':[{'‸id':1}]}""")))
        assertEquals("**inner**\n\nInner.\n\nSchema: Fake", hover(schema, j("""{'obj':{'inner':‸1}}""")))
        assertEquals("**inner**\n\nInner.\n\nSchema: Fake", hover(schema, "obj:\n  inner: ‸1", yaml = true))
        assertEquals("**id**\n\nThe id.\n\nSchema: Fake", hover(schema, "list:\n  - id: ‸1", yaml = true))
    }

    @Test
    fun `a scalar array item shows the schema of its index and the space inside an object shows the member`() {
        val schema =
            j(
                """{'properties':{'l':{'description':'List.','items':{'description':'Item.'}},
                'o':{'description':'Obj.','properties':{}}}}""",
            )
        assertEquals("**l**\n\nItem.\n\nSchema: Fake", hover(schema, j("""{'l':[‸1]}""")))
        assertEquals("**o**\n\nObj.\n\nType: object\n\nSchema: Fake", hover(schema, j("""{'o':{ ‸ }}""")))
        assertEquals("**l**\n\nList.\n\nType: array\n\nSchema: Fake", hover(schema, j("""{'l':[1,‸ 2]}""")))
    }

    @Test
    fun `the root shows its title and nothing outside the document is described`() {
        val schema = j("""{'title':'Config','description':'Root.','properties':{'a':{}}}""")
        assertEquals("**Config**\n\nRoot.\n\nType: object\n\nSchema: Fake", hover(schema, j("""{‸ 'a':1}""")))
        assertNull(hover(schema, j("""{'a':1}‸""")))
        assertNull(hover(j("""{'properties':{'a':{}}}"""), j("""{‸ 'a':1}""")))
    }

    @Test
    fun `an unavailable schema gives null`() {
        val (store, _) = FakeSchemas.single("{}")
        val doc = JsonTrees.json("{\"a\":1}", JsonDialect.JSONC) { false }!!.first()
        assertNull(SchemaHover.at(store, FakeSchemas.ref("https://x.test/none.json"), doc, 2))
    }

    @Test
    fun `a bundled schema describes the type key of package json`() {
        val ref = FakeSchemas.bundled("package.json")
        val text = "{\"type\": \"module\"}"
        val doc = JsonTrees.json(text, JsonDialect.JSONC) { false }!!.first()
        val markdown = SchemaHover.at(FakeSchemas.real, ref, doc, 3)!!.markdown
        assertEquals(
            true,
            markdown.startsWith("**type**\n\nWhen set to \"module\"") &&
                markdown.endsWith("Default: commonjs\n\nAllowed: commonjs, module\n\nSchema: package.json"),
            markdown,
        )
    }

    @Test
    fun `the offsets at the edges of a key, a value, an item and the root`() {
        val schema =
            j(
                """{'properties':{'plain':{'type':'integer'},'l':{'items':{'description':'Item.'},'description':'List.'}}}""",
            )
        val plain = "**plain**\n\nType: integer\n\nSchema: Fake"
        // `{"plain":1}`: the key is [1, 8), the colon is 8, the value is [9, 10), the brace closes at 10
        assertEquals(plain, hover(schema, j("""{'plai‸n':1}""")))
        assertNull(hover(schema, j("""{'plain'‸:1}""")))
        assertEquals(plain, hover(schema, j("""{'plain':‸1}""")))
        assertNull(hover(schema, j("""{'plain':1‸}""")))
        assertNull(hover(schema, j("""‸ {'plain':1}""")))
        val list = "**l**\n\nList.\n\nType: array\n\nSchema: Fake"
        val item = "**l**\n\nItem.\n\nSchema: Fake"
        assertEquals(item, hover(schema, j("""{'l':[1,‸2]}""")))
        assertEquals(item, hover(schema, j("""{'l':[‸1,2]}""")))
        assertEquals(list, hover(schema, j("""{'l':[1‸,2]}""")))
    }

    @Test
    fun `the root with only a description or only a title, and an item of a root array`() {
        assertEquals(
            "Only.\n\nType: object\n\nSchema: Fake",
            hover(j("""{'description':'Only.','properties':{}}"""), j("""{‸ }""")),
        )
        assertEquals("**T**\n\nSchema: Fake", hover(j("""{'title':'T'}"""), j("""{‸ }""")))
        assertEquals("Item.\n\nSchema: Fake", hover(j("""{'items':{'description':'Item.'}}"""), j("""[‸1]""")))
        assertEquals("**T**\n\nSchema: Fake", hover(j("""{'properties':{'a':{'title':'T'}}}"""), j("""{'a‸':1}""")))
    }

    @Test
    fun `an offset just before the root is outside and the first character of the root is inside`() {
        val schema = j("""{'title':'Config'}""")
        assertNull(hover(schema, j("""‸ {}""")))
        assertEquals("**Config**\n\nSchema: Fake", hover(schema, j(""" ‸{}""")))
    }
}
