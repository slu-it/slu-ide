package dev.sluide.jsonschema.walk

import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonTrees
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.PathSegment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The schema nodes found at a path, through every combinator, on synthetic schemas. Nodes are named by `title`. */
class SchemaWalkerTest {
    private fun key(name: String) = PathSegment.Key(name)

    private fun idx(i: Int) = PathSegment.Index(i)

    private fun titles(
        schema: String,
        path: List<PathSegment>,
        instance: String? = null,
        more: Array<Pair<String, String>> = emptyArray(),
        typing: Boolean = false,
    ): List<String> {
        val (store, ref) = FakeSchemas.single(schema, *more)
        val value: JsonValue? = instance?.let { JsonTrees.json(it, JsonDialect.JSONC) { false }!!.single().root }
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        return walker
            .schemasAt(
                path,
                value,
                typing,
            ).filterNot { it.annotationOnly }
            .mapNotNull { it.node.get("title")?.stringValue() }
    }

    @Test
    fun `properties lead to the property schema`() {
        val schema = j("""{'title':'root','properties':{'a':{'title':'A','properties':{'b':{'title':'B'}}}}}""")
        assertEquals(listOf("root"), titles(schema, emptyList()))
        assertEquals(listOf("A"), titles(schema, listOf(key("a"))))
        assertEquals(listOf("B"), titles(schema, listOf(key("a"), key("b"))))
        assertEquals(emptyList<String>(), titles(schema, listOf(key("zzz"))))
    }

    @Test
    fun `patternProperties match by regex and additionalProperties only when nothing matched`() {
        val schema =
            j(
                """{'patternProperties':{'^x-':{'title':'X'},'y$':{'title':'Y'}},'additionalProperties':{'title':'Other'},
                'properties':{'p':{'title':'P'}}}""",
            )
        assertEquals(listOf("X"), titles(schema, listOf(key("x-1"))))
        assertEquals(listOf("X", "Y"), titles(schema, listOf(key("x-y"))))
        assertEquals(listOf("P"), titles(schema, listOf(key("p"))))
        assertEquals(listOf("Other"), titles(schema, listOf(key("q"))))
    }

    @Test
    fun `an invalid pattern matches nothing and a boolean additionalProperties adds no node`() {
        val schema = j("""{'patternProperties':{'(':{'title':'Bad'}},'additionalProperties':false}""")
        assertEquals(emptyList<String>(), titles(schema, listOf(key("a"))))
    }

    @Test
    fun `items prefixItems and the array form of items select by index`() {
        val single = j("""{'items':{'title':'All'}}""")
        assertEquals(listOf("All"), titles(single, listOf(idx(5))))
        val prefix = j("""{'prefixItems':[{'title':'First'}],'items':{'title':'Rest'}}""")
        assertEquals(listOf("First"), titles(prefix, listOf(idx(0))))
        assertEquals(listOf("Rest"), titles(prefix, listOf(idx(1))))
        val tuple = j("""{'items':[{'title':'T0'},{'title':'T1'}],'additionalItems':{'title':'Extra'}}""")
        assertEquals(listOf("T1"), titles(tuple, listOf(idx(1))))
        assertEquals(listOf("Extra"), titles(tuple, listOf(idx(2))))
    }

    @Test
    fun `allOf anyOf oneOf if then else and dependentSchemas all apply`() {
        val schema =
            j(
                """{'title':'R','allOf':[{'title':'All'}],'anyOf':[{'title':'Any'}],'oneOf':[{'title':'One1'},{'title':'One2'}],
                'if':{'title':'If'},'then':{'title':'Then'},'else':{'title':'Else'},
                'dependentSchemas':{'k':{'title':'Dep'}},'dependencies':{'j':{'title':'Dep7'},'l':['x']}}""",
            )
        assertEquals(
            listOf("R", "All", "Any", "One1", "One2", "If", "Then", "Else", "Dep", "Dep7"),
            titles(schema, emptyList()),
        )
    }

    @Test
    fun `a combinator below a property reaches the property of a branch`() {
        val schema =
            j("""{'properties':{'a':{'oneOf':[{'title':'S'},{'title':'O','properties':{'b':{'title':'B'}}}]}}}""")
        assertEquals(listOf("B"), titles(schema, listOf(key("a"), key("b"))))
    }

    @Test
    fun `refs follow pointers into definitions and defs`() {
        val schema =
            j(
                """{'definitions':{'d':{'title':'D'}},'§defs':{'e':{'title':'E'},'a~b':{'title':'Tilde'},'s/t':{'title':'Slash'}},
                'properties':{'d':{'§ref':'#/definitions/d'},'e':{'§ref':'#/§defs/e'},
                't':{'§ref':'#/§defs/a~0b'},'s':{'§ref':'#/§defs/s~1t'},'m':{'§ref':'#/nope'}}}""",
            )
        assertEquals(listOf("D"), titles(schema, listOf(key("d"))))
        assertEquals(listOf("E"), titles(schema, listOf(key("e"))))
        assertEquals(listOf("Tilde"), titles(schema, listOf(key("t"))))
        assertEquals(listOf("Slash"), titles(schema, listOf(key("s"))))
        assertEquals(emptyList<String>(), titles(schema, listOf(key("m"))))
    }

    @Test
    fun `a ref cycle ends and a self reference still reaches its properties`() {
        val schema =
            j(
                """{'title':'R','properties':{'child':{'§ref':'#'},'x':{'§ref':'#/definitions/a'}},
                'definitions':{'a':{'§ref':'#/definitions/b'},'b':{'§ref':'#/definitions/a'}}}""",
            )
        assertEquals(listOf("R"), titles(schema, listOf(key("child"), key("child"))))
        assertEquals(emptyList<String>(), titles(schema, listOf(key("x"))))
    }

    @Test
    fun `draft-07 ignores the siblings of a ref and 2019-09 keeps them`() {
        fun schema(dialect: String) =
            j("""{'§schema':'$dialect','definitions':{'t':{'title':'Target'}},""") +
                j("""'allOf':[{'§ref':'#/definitions/t','title':'Sib'}]}""")
        val draft7 = schema("http://json-schema.org/draft-07/schema#")
        val later = schema("https://json-schema.org/draft/2019-09/schema")
        assertEquals(listOf("Target"), titles(draft7, emptyList()))
        assertEquals(listOf("Sib", "Target"), titles(later, emptyList()))
    }

    @Test
    fun `the ref node of draft-07 still gives its description as an annotation`() {
        val schema =
            j(
                """{'definitions':{'t':{'type':'string'}},'properties':{'a':{'§ref':'#/definitions/t','description':'beside'}}}""",
            )
        val (store, ref) = FakeSchemas.single(schema)
        val leaves = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref))).schemasAt(listOf(key("a")))
        assertEquals(listOf(true, false), leaves.map { it.annotationOnly })
        assertEquals("beside", SchemaFacts.description(leaves))
        assertEquals(listOf("string"), SchemaFacts.types(leaves))
    }

    @Test
    fun `id and anchor refs resolve also when nested`() {
        val schema =
            j(
                """{'§id':'https://x.test/root.json','properties':{
                'a':{'§ref':'#frag'},'b':{'§ref':'https://x.test/inner.json'},'c':{'§ref':'inner.json#deep'}},
                'definitions':{'one':{'§anchor':'frag','title':'Anchored'},
                'two':{'§id':'inner.json','title':'Inner','definitions':{'x':{'§anchor':'deep','title':'Deep'}}}}}""",
            )
        assertEquals(listOf("Anchored"), titles(schema, listOf(key("a"))))
        assertEquals(listOf("Inner"), titles(schema, listOf(key("b"))))
        assertEquals(listOf("Deep"), titles(schema, listOf(key("c"))))
    }

    @Test
    fun `a draft-07 id with a hash is an anchor`() {
        val schema = j("""{'properties':{'a':{'§ref':'#here'}},'definitions':{'x':{'§id':'#here','title':'Here'}}}""")
        assertEquals(listOf("Here"), titles(schema, listOf(key("a"))))
    }

    @Test
    fun `relative refs load other documents of the store`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'other.json'},'b':{'§ref':'sub/more.json#/definitions/m'},'c':{'§ref':'missing.json'}}}""",
            )
        val more =
            arrayOf(
                "https://x.test/other.json" to j("""{'title':'Other'}"""),
                "https://x.test/sub/more.json" to
                    j("""{'definitions':{'m':{'title':'More','properties':{'z':{'§ref':'../other.json'}}}}}"""),
            )
        assertEquals(listOf("Other"), titles(schema, listOf(key("a")), more = more))
        assertEquals(listOf("More"), titles(schema, listOf(key("b")), more = more))
        assertEquals(listOf("Other"), titles(schema, listOf(key("b"), key("z")), more = more))
        assertEquals(emptyList<String>(), titles(schema, listOf(key("c")), more = more))
    }

    @Test
    fun `a const discriminator narrows oneOf branches by the instance`() {
        val schema =
            j(
                """{'oneOf':[
                {'title':'A','properties':{'type':{'const':'a'},'x':{'title':'XA'}}},
                {'title':'B','properties':{'type':{'enum':['b','bb']},'x':{'title':'XB'}}},
                {'title':'C','properties':{'type':{'const':3}}}]}""",
            )
        assertEquals(listOf("A", "B", "C"), titles(schema, emptyList()))
        assertEquals(listOf("A", "C"), titles(schema, emptyList(), instance = j("""{'type':'a'}""")))
        assertEquals(listOf("B", "C"), titles(schema, emptyList(), instance = j("""{'type':'bb'}""")))
        assertEquals(listOf("XB"), titles(schema, listOf(key("x")), instance = j("""{'type':'b','x':1}""")))
        // a branch that cannot be compared (a number const) stays
        assertEquals(listOf("C"), titles(schema, emptyList(), instance = j("""{'type':'zz'}""")))
        // nothing fits: every branch stays
        val two =
            j(
                """{'anyOf':[{'title':'A','properties':{'t':{'const':'a'}}},{'title':'B','properties':{'t':{'const':'b'}}}]}""",
            )
        assertEquals(listOf("A", "B"), titles(two, emptyList(), instance = j("""{'t':'zz'}""")))
        // a non-string member does not narrow
        assertEquals(listOf("A", "B", "C"), titles(schema, emptyList(), instance = j("""{'type':3}""")))
    }

    @Test
    fun `only the requirements of a branch discriminate, not its conditions or alternatives`() {
        val nested =
            j(
                """{'oneOf':[{'anyOf':[{'title':'Na','properties':{'kind':{'const':'a'}}},
                {'title':'Nb','properties':{'kind':{'const':'b'}}}]},
                {'title':'C','properties':{'kind':{'const':'c'}}}]}""",
            )
        assertEquals(listOf("Nb"), titles(nested, emptyList(), instance = j("""{'kind':'b'}""")))
        val conditional =
            j(
                """{'oneOf':[{'title':'If','if':{'properties':{'kind':{'const':'a'}}}},
                {'title':'Z','properties':{'kind':{'const':'z'}}}]}""",
            )
        assertEquals(listOf("If"), titles(conditional, emptyList(), instance = j("""{'kind':'b'}""")))
        val shadowed =
            j(
                """{'oneOf':[{'anyOf':[{'title':'Na','properties':{'kind':{'const':'a'}}},
                {'title':'Nb','properties':{'kind':{'const':'b'}}}]},
                {'title':'Q','properties':{'kind':{'const':'b'}}}]}""",
            )
        assertEquals(listOf("Nb", "Q"), titles(shadowed, emptyList(), instance = j("""{'kind':'b'}""")))
        val dependent =
            j(
                """{'oneOf':[{'title':'D','dependentSchemas':{'x':{'properties':{'kind':{'const':'a'}}}}},
                {'title':'Z','properties':{'kind':{'const':'z'}}}]}""",
            )
        assertEquals(listOf("D"), titles(dependent, emptyList(), instance = j("""{'kind':'b'}""")))
        // the requirements reached through $ref and allOf still discriminate
        val required =
            j(
                """{'oneOf':[{'allOf':[{'§ref':'#/definitions/a'}]},{'title':'B','properties':{'kind':{'const':'b'}}}],
                'definitions':{'a':{'title':'A','properties':{'kind':{'const':'a'}}}}}""",
            )
        assertEquals(listOf("B"), titles(required, emptyList(), instance = j("""{'kind':'b'}""")))
    }

    @Test
    fun `typing a discriminator value does not narrow by the value typed so far`() {
        val schema =
            j(
                """{'oneOf':[{'properties':{'kind':{'title':'KA','enum':['a','ab']}}},
                {'properties':{'kind':{'title':'KB','const':'b'}}}]}""",
            )
        val typed = j("""{'kind':'a'}""")
        assertEquals(listOf("KA"), titles(schema, listOf(key("kind")), instance = typed))
        assertEquals(listOf("KA", "KB"), titles(schema, listOf(key("kind")), instance = typed, typing = true))
        // deeper: the object that holds the typed member is the one that is not narrowed by it
        val deep = j("""{'properties':{'o':""") + schema + "}}"
        assertEquals(
            listOf("KA", "KB"),
            titles(deep, listOf(key("o"), key("kind")), instance = j("""{'o':{'kind':'a'}}"""), typing = true),
        )
        // another member still narrows
        val other =
            j(
                """{'oneOf':[{'properties':{'kind':{'title':'KA','const':'a'},'t':{'const':'x'}}},
                {'properties':{'kind':{'title':'KB','const':'b'},'t':{'const':'y'}}}]}""",
            )
        assertEquals(
            listOf("KB"),
            titles(other, listOf(key("kind")), instance = j("""{'t':'y','kind':'a'}"""), typing = true),
        )
    }

    @Test
    fun `a schema that is no object or has no text gives nothing`() {
        val (store, ref) = FakeSchemas.single("[1]")
        assertEquals(null, SchemaIndexes.of(store, ref))
        assertEquals(null, SchemaIndexes.of(store, FakeSchemas.ref("https://x.test/none.json")))
        assertEquals(null, SchemaIndexes.of(FakeSchemas.single("not json").first, ref))
    }

    @Test
    fun `an index is reused for the same store and schema`() {
        val (store, ref) = FakeSchemas.single(j("""{'title':'one'}"""))
        assertTrue(SchemaIndexes.of(store, ref) === SchemaIndexes.of(store, ref))
    }
}
