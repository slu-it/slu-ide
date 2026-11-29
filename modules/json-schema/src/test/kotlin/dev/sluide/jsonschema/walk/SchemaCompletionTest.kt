package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaCompletion
import dev.sluide.jsonschema.SchemaItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Completion items on synthetic schemas: keys, values, insert texts, the scalar-item rule. */
class SchemaCompletionTest {
    private fun items(
        schema: String,
        marked: String,
        yaml: Boolean = false,
        withDoc: Boolean = true,
        vararg more: Pair<String, String>,
    ): List<SchemaItem> {
        val (store, ref) = FakeSchemas.single(schema, *more)
        val spot = FakeSchemas.spot(marked, yaml)
        return SchemaCompletion.items(store, ref, spot.doc.takeIf { withDoc }, spot.place, yaml)
    }

    private fun labels(list: List<SchemaItem>) = list.map { it.label }

    // Keys

    @Test
    fun `keys come in schema order without the present ones and deprecated last`() {
        val schema =
            j(
                """{'properties':{'a':{},'old':{'deprecated':true},'b':{},'gone':{'deprecationMessage':'x'},'c':{}}}""",
            )
        assertEquals(listOf("a", "b", "c", "old", "gone"), labels(items(schema, j("""{'‸'}"""))))
        assertEquals(listOf("a", "b", "old", "gone"), labels(items(schema, j("""{'c':1,'x‸'}"""))))
    }

    @Test
    fun `the detail names the type`() {
        val schema =
            j(
                """{'properties':{'s':{'type':'string'},'u':{'type':['string','number']},'o':{'properties':{}},
                'a':{'items':{}},'e':{'type':'string','enum':['x']},'k':{'const':1},'n':{}}}""",
            )
        val byLabel = items(schema, j("""{'‸'}""")).associate { it.label to it.detail }
        assertEquals("string", byLabel["s"])
        assertEquals("string | number", byLabel["u"])
        assertEquals("object", byLabel["o"])
        assertEquals("array", byLabel["a"])
        assertEquals("enum", byLabel["e"])
        assertEquals("enum", byLabel["k"])
        assertNull(byLabel["n"])
    }

    @Test
    fun `the doc escapes the tags of a description and keeps a markdownDescription as given`() {
        val schema =
            j(
                """{'properties':{'d':{'description':'Plain *text* with <b>tags</b> and a < b, <job_id>'},
                'm':{'description':'ignored','markdownDescription':'**Mark** <br/>down'},'n':{}}}""",
            )
        val docs = items(schema, j("""{'‸'}""")).associate { it.label to it.doc }
        assertEquals("Plain *text* with \\<b>tags\\</b> and a \\< b, \\<job_id>", docs["d"])
        assertEquals("**Mark** <br/>down", docs["m"])
        assertNull(docs["n"])
    }

    @Test
    fun `keys of every branch and of refs and allOf are offered once`() {
        val schema =
            j(
                """{'allOf':[{'§ref':'#/definitions/base'}],'oneOf':[{'properties':{'x':{}}},{'properties':{'y':{},'a':{}}}],
                'if':{'properties':{'cond':{}}},'then':{'properties':{'t':{}}},'else':{'properties':{'e':{}}},
                'properties':{'own':{}},'definitions':{'base':{'properties':{'a':{}}}}}""",
            )
        assertEquals(
            listOf("own", "a", "x", "y", "cond", "t", "e"),
            labels(items(schema, j("""{'‸'}"""))),
        )
    }

    @Test
    fun `the keys of the object at the path are offered`() {
        val schema = j("""{'properties':{'a':{'properties':{'inner':{}}},'b':{}}}""")
        assertEquals(listOf("inner"), labels(items(schema, j("""{'a':{'‸'}}"""))))
        assertEquals(emptyList<String>(), labels(items(schema, j("""{'zzz':{'‸'}}"""))))
    }

    @Test
    fun `a discriminator in the document narrows the branches and without a tree all of them show`() {
        val schema =
            j(
                """{'oneOf':[{'properties':{'type':{'const':'a'},'xa':{}}},{'properties':{'type':{'const':'b'},'xb':{}}}]}""",
            )
        val marked = j("""{'type':'a','‸':1}""")
        assertEquals(listOf("xa"), labels(items(schema, marked)))
        assertEquals(
            listOf("xa", "xb"),
            labels(items(schema, marked, withDoc = false)),
        )
    }

    @Test
    fun `a key typed under a member that parses as a string narrows by nothing`() {
        val schema =
            j(
                """{'oneOf':[{'properties':{'o':{'const':'x','properties':{'p1':{}}}}},
                {'properties':{'o':{'properties':{'p2':{}}}}}]}""",
            )
        assertEquals(listOf("p1", "p2"), labels(items(schema, "o:\n  ke‸", yaml = true)))
    }

    @Test
    fun `typing the discriminator value offers every value that starts the same`() {
        val schema =
            j(
                """{'oneOf':[{'properties':{'kind':{'enum':['a','ab']}}},{'properties':{'kind':{'const':'b'}}}]}""",
            )
        assertEquals(listOf("a", "ab", "b"), labels(items(schema, j("""{'kind':'b‸'}"""))))
    }

    @Test
    fun `a schema that is not available gives no items`() {
        val (store, _) = FakeSchemas.single("{}")
        val spot = FakeSchemas.spot(j("""{'‸'}"""), false)
        val none = FakeSchemas.ref("https://x.test/none.json")
        assertEquals(emptyList<SchemaItem>(), SchemaCompletion.items(store, none, spot.doc, spot.place, false))
    }

    // Insert texts

    @Test
    fun `JSON keys insert the quoted key and a colon whatever quote state the caret is in`() {
        val schema = j("""{'properties':{'name':{},'we\'ird':{}}}""")
        for (marked in listOf("""{‸}""", """{"‸"}""", """{"na‸"}""", """{"na‸""", """{na‸}""")) {
            val insert = items(schema, marked).first { it.label == "name" }.insert
            assertEquals(j("'name': "), insert, marked)
        }
        assertEquals("\"we\\\"ird\": ", items(schema, "{‸}").first { it.label == "we\"ird" }.insert)
    }

    @Test
    fun `JSON keys with a scalar default add it encoded as JSON`() {
        val schema =
            j(
                """{'properties':{'s':{'default':'module'},'n':{'default':5},'f':{'default':1.5},'b':{'default':false},
                'o':{'default':{'a':1}},'l':{'default':[1]},'z':{'default':null},'q':{'default':'a\'b'},
                'empty':{'default':''}}}""",
            )
        val inserts = items(schema, "{‸}").associate { it.label to it.insert }
        assertEquals(j("'s': 'module'"), inserts["s"])
        assertEquals(j("'n': 5"), inserts["n"])
        assertEquals(j("'f': 1.5"), inserts["f"])
        assertEquals(j("'b': false"), inserts["b"])
        assertEquals(j("'o': "), inserts["o"])
        assertEquals(j("'l': "), inserts["l"])
        assertEquals(j("'z': "), inserts["z"])
        assertEquals("\"q\": \"a\\\"b\"", inserts["q"])
        assertEquals(j("'empty': "), inserts["empty"])
    }

    @Test
    fun `YAML keys insert the key and a colon and the default as a YAML scalar`() {
        val schema =
            j(
                """{'properties':{'plain':{'default':'module'},'yes':{'default':'yes'},'n':{'default':5},
                'b':{'default':true},'empty':{'default':''}}}""",
            )
        val inserts = items(schema, "‸", yaml = true).associate { it.label to it.insert }
        assertEquals("empty: ", inserts["empty"])
        assertEquals("plain: module", inserts["plain"])
        assertEquals("yes: \"yes\"", inserts["yes"])
        assertEquals("n: 5", inserts["n"])
        assertEquals("b: true", inserts["b"])
    }

    @Test
    fun `YAML keys are quoted only when plain would not parse`() {
        val schema = j("""{'properties':{'on':{},'a b':{},'a: b':{},'-':{},'#c':{},'1':{},'x#y':{}}}""")
        val inserts = items(schema, "‸", yaml = true).associate { it.label to it.insert }
        assertEquals("on: ", inserts["on"])
        assertEquals("a b: ", inserts["a b"])
        assertEquals("\"a: b\": ", inserts["a: b"])
        assertEquals("\"-\": ", inserts["-"])
        assertEquals("\"#c\": ", inserts["#c"])
        assertEquals("1: ", inserts["1"])
        assertEquals("x#y: ", inserts["x#y"])
    }

    @Test
    fun `YAML object and array keys without a default go on the next line two spaces in`() {
        val schema =
            j(
                """{'properties':{'obj':{'type':'object'},'arr':{'type':'array'},'inf':{'properties':{}},
                'mixed':{'type':['object','string']},'obd':{'type':'object','default':{}},'str':{'type':'string'}}}""",
            )
        val flat = items(schema, "‸", yaml = true).associate { it.label to it.insert }
        assertEquals("obj:\n  ", flat["obj"])
        assertEquals("arr:\n  - ", flat["arr"])
        assertEquals("inf:\n  ", flat["inf"])
        assertEquals("mixed: ", flat["mixed"])
        assertEquals("obd:\n  ", flat["obd"])
        assertEquals("str: ", flat["str"])
        val inner = schema.removeSurrounding("{", "}")
        val wrapped = j("""{'properties':{'a':{'properties':{'b':{""") + inner + "}}}}}"
        val nested = items(wrapped, "a:\n  b:\n    ‸", yaml = true).associate { it.label to it.insert }
        assertEquals("obj:\n      ", nested["obj"])
        assertEquals("arr:\n      - ", nested["arr"])
    }

    @Test
    fun `JSON objects and arrays insert only the key`() {
        val schema = j("""{'properties':{'obj':{'type':'object'},'arr':{'type':'array'}}}""")
        val inserts = items(schema, "{‸}").associate { it.label to it.insert }
        assertEquals(j("'obj': "), inserts["obj"])
        assertEquals(j("'arr': "), inserts["arr"])
    }

    // Values

    @Test
    fun `values are the enum and const values, true and false for booleans and null for null`() {
        val schema =
            j(
                """{'properties':{'e':{'enum':['a','b',3,null,true]},'c':{'const':'only'},'b':{'type':'boolean'},
                'n':{'type':'null'},'bn':{'type':['boolean','null']},'o':{'enum':[{'x':1},'k']},'free':{'type':'string'}}}""",
            )
        assertEquals(listOf("a", "b", "3", "null", "true"), labels(items(schema, j("""{'e':‸}"""))))
        assertEquals(listOf("only"), labels(items(schema, j("""{'c':‸}"""))))
        assertEquals(listOf("true", "false"), labels(items(schema, j("""{'b':‸}"""))))
        assertEquals(listOf("null"), labels(items(schema, j("""{'n':‸}"""))))
        assertEquals(listOf("true", "false"), labels(items(schema, j("""{'bn':‸}"""))))
        assertEquals(listOf("k"), labels(items(schema, j("""{'o':‸}"""))))
        assertEquals(emptyList<String>(), labels(items(schema, j("""{'free':‸}"""))))
    }

    @Test
    fun `null is offered only when nothing else is allowed or when it is listed`() {
        val schema =
            j(
                """{'properties':{'n':{'type':'null'},'sn':{'type':['string','null']},
                'en':{'type':['string','null'],'enum':['a']},'listed':{'enum':['a',null]},'only':{'type':['null']}}}""",
            )
        assertEquals(listOf("null"), labels(items(schema, j("""{'n':‸}"""))))
        assertEquals(emptyList<String>(), labels(items(schema, j("""{'sn':‸}"""))))
        assertEquals(listOf("a"), labels(items(schema, j("""{'en':‸}"""))))
        assertEquals(listOf("a", "null"), labels(items(schema, j("""{'listed':‸}"""))))
        assertEquals(listOf("null"), labels(items(schema, j("""{'only':‸}"""))))
    }

    @Test
    fun `a type list with a number in it names its strings only`() {
        val schema = j("""{'properties':{'t':{'type':['string',5]}}}""")
        assertEquals("string", items(schema, j("""{'‸'}""")).single().detail)
    }

    @Test
    fun `the siblings of a draft-07 ref offer no values and a number as a keyword is ignored`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'#/definitions/t','enum':['ignored']},
                'm':{'markdownDescription':5,'description':'D','enum':{'x':1},'enumDescriptions':[5]},
                'e':{'enum':['a'],'enumDescriptions':[5]}},'definitions':{'t':{'enum':['real']}}}""",
            )
        assertEquals(listOf("real"), labels(items(schema, j("""{'a':‸}"""))))
        assertEquals("D", items(schema, j("""{'‸'}""")).first { it.label == "m" }.doc)
        assertEquals(emptyList<String>(), labels(items(schema, j("""{'m':‸}"""))))
        assertNull(items(schema, j("""{'e':‸}""")).single().doc)
    }

    @Test
    fun `a default that is null gives no value and does not change the detail`() {
        val schema = j("""{'properties':{'i':{'type':'integer','default':null}}}""")
        assertEquals(emptyList<String>(), labels(items(schema, j("""{'i':‸}"""))))
        assertEquals("integer", items(schema, j("""{'‸'}""")).single().detail)
    }

    @Test
    fun `an object place with keys and a value list offers only the keys`() {
        val schema = j("""{'properties':{'o':{'properties':{'k':{}},'enum':['x']}}}""")
        assertEquals(listOf("k"), labels(items(schema, j("""{'o':{'‸'}}"""))))
    }

    @Test
    fun `a boolean enum is not offered twice and the detail names the kind`() {
        val schema = j("""{'properties':{'b':{'type':'boolean','enum':[true]},'m':{'enum':['s',1,1.5,false,null]}}}""")
        val b = items(schema, j("""{'b':‸}"""))
        assertEquals(listOf("true", "false"), labels(b))
        val m = items(schema, j("""{'m':‸}""")).associate { it.label to it.detail }
        assertEquals(
            mapOf("s" to "string", "1" to "integer", "1.5" to "number", "false" to "boolean", "null" to "null"),
            m,
        )
    }

    @Test
    fun `the default comes first among the values`() {
        val schema =
            j(
                """{'properties':{'t':{'enum':['commonjs','module'],'default':'module'},'u':{'type':'string','default':'x'}}}""",
            )
        assertEquals(listOf("module", "commonjs"), labels(items(schema, j("""{'t':‸}"""))))
        assertEquals(listOf("x"), labels(items(schema, j("""{'u':‸}"""))))
    }

    @Test
    fun `an empty string default is not offered as a value`() {
        val schema = j("""{'properties':{'u':{'type':'string','default':''}}}""")
        assertEquals(emptyList<String>(), labels(items(schema, j("""{'u':‸}"""))))
    }

    @Test
    fun `JSON values are quoted when strings`() {
        val schema = j("""{'properties':{'e':{'enum':['a\'b',2,true,null]}}}""")
        val inserts = items(schema, j("""{'e':‸}""")).map { it.insert }
        assertEquals(listOf("\"a\\\"b\"", "2", "true", "null"), inserts)
        for (marked in listOf("""{"e":"‸"}""", """{"e":"a‸"}""", """{"e":a‸}""")) {
            assertEquals("\"a\\\"b\"", items(schema, marked).first().insert, marked)
        }
    }

    @Test
    fun `YAML values are written as YAML scalars`() {
        val schema = j("""{'properties':{'e':{'enum':['plain','yes','x y',3,true,null]}}}""")
        val inserts = items(schema, "e: ‸", yaml = true).map { it.insert }
        assertEquals(listOf("plain", "\"yes\"", "x y", "3", "true", "null"), inserts)
    }

    @Test
    fun `enum descriptions become the doc of their value`() {
        val schema =
            j(
                """{'properties':{'e':{'enum':['a','b'],'enumDescriptions':['first'],'markdownEnumDescriptions':['**one**']}}}""",
            )
        assertEquals(listOf("**one**", null), items(schema, j("""{'e':‸}""")).map { it.doc })
        val plain = j("""{'properties':{'e':{'enum':['a','b'],'enumDescriptions':['first']}}}""")
        assertEquals(listOf("first", null), items(plain, j("""{'e':‸}""")).map { it.doc })
    }

    @Test
    fun `values of array items and of a YAML sequence`() {
        val schema = j("""{'properties':{'l':{'type':'array','items':{'enum':['x','y']}}}}""")
        assertEquals(listOf("x", "y"), labels(items(schema, j("""{'l':[‸]}"""))))
        assertEquals(listOf("x", "y"), labels(items(schema, "l:\n  - ‸", yaml = true)))
    }

    // The scalar-item rule

    @Test
    fun `a word in a list item offers the keys of the item and then its enum values`() {
        val schema =
            j(
                """{'properties':{'on':{'oneOf':[{'enum':['push','pull_request']},{'type':'array','items':{'enum':['push','pull_request']}}]},
                'objs':{'type':'array','items':{'properties':{'name':{}},'enum':['plain']}}}}""",
            )
        assertEquals(listOf("push", "pull_request"), labels(items(schema, "on: [pu‸", yaml = true)))
        assertEquals(listOf("push", "pull_request"), labels(items(schema, "on:\n  - pu‸", yaml = true)))
        assertEquals(listOf("name", "plain"), labels(items(schema, "objs:\n  - na‸", yaml = true)))
        // JSON has no key place in an array: a value place offers values only
        assertEquals(listOf("plain"), labels(items(schema, j("""{'objs':[‸]}"""))))
    }

    @Test
    fun `an empty YAML list item offers the keys of the item and then its values`() {
        val schema =
            j(
                """{'properties':{'objs':{'type':'array','items':{'properties':{'name':{},'o':{'type':'object'}},
                'enum':['plain']}},'plain':{'type':'array','items':{'type':'string','enum':['x']}},
                'o':{'properties':{'k':{}},'enum':['x']}}}""",
            )
        assertEquals(listOf("name", "o", "plain"), labels(items(schema, "objs:\n  - ‸", yaml = true)))
        // the keys of the item stand two columns right of its dash
        val nested = items(schema, "objs:\n  - ‸", yaml = true).associate { it.label to it.insert }
        assertEquals("name: ", nested["name"])
        assertEquals("o:\n      ", nested["o"])
        assertEquals(listOf("x"), labels(items(schema, "plain:\n  - ‸", yaml = true)))
        // JSON and a flow sequence have no place for a key there
        assertEquals(listOf("plain"), labels(items(schema, j("""{'objs':[‸]}"""))))
        assertEquals(listOf("plain"), labels(items(schema, "objs: [‸", yaml = true)))
        // a value behind a key is no item, even when its schema has keys
        assertEquals(listOf("x"), labels(items(schema, "o: ‸", yaml = true)))
    }

    // YAML flow context

    @Test
    fun `YAML keys of object and array type insert the key only inside a flow collection`() {
        val schema =
            j(
                """{'properties':{'build':{'properties':{'steps':{'type':'array'},'o':{'type':'object'},'n':{'default':1}}}}}""",
            )
        val flow = items(schema, "build: {‸}", yaml = true).associate { it.label to it.insert }
        assertEquals(mapOf("steps" to "steps: ", "o" to "o: ", "n" to "n: 1"), flow)
        val block = items(schema, "build:\n  ‸", yaml = true).associate { it.label to it.insert }
        assertEquals("steps:\n    - ", block["steps"])
        assertEquals("o:\n    ", block["o"])
    }

    @Test
    fun `YAML scalars with flow indicators are quoted inside a flow collection only`() {
        val schema =
            j(
                """{'properties':{'on':{'type':'array','items':{'enum':['a,b','x]','plain']}},'k':{'properties':{'a,b':{},'d':{'default':'p,q'}}}}}""",
            )
        assertEquals(listOf("\"a,b\"", "\"x]\"", "plain"), items(schema, "on: [‸", yaml = true).map { it.insert })
        assertEquals(listOf("a,b", "x]", "plain"), items(schema, "on:\n  - ‸", yaml = true).map { it.insert })
        // a word in a flow item is the scalar item itself
        assertEquals(listOf("\"a,b\"", "\"x]\"", "plain"), items(schema, "on: [a‸", yaml = true).map { it.insert })
        val flow = items(schema, "k: {‸}", yaml = true).associate { it.label to it.insert }
        assertEquals("\"a,b\": ", flow["a,b"])
        assertEquals("d: \"p,q\"", flow["d"])
        val block = items(schema, "k:\n  ‸", yaml = true).associate { it.label to it.insert }
        assertEquals("a,b: ", block["a,b"])
        assertEquals("d: p,q", block["d"])
    }

    @Test
    fun `an item that already has keys offers keys only`() {
        val schema =
            j("""{'properties':{'objs':{'type':'array','items':{'properties':{'name':{},'b':{}},'enum':['plain']}}}}""")
        assertEquals(listOf("b"), labels(items(schema, "objs:\n  - name: x\n    ‸", yaml = true)))
    }

    @Test
    fun `a ref node of draft-07 gives its keys from the target only`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'#/definitions/t','properties':{'ignored':{}}}},
                'definitions':{'t':{'properties':{'used':{}}}}}""",
            )
        assertEquals(listOf("used"), labels(items(schema, j("""{'a':{'‸'}}"""))))
    }

    @Test
    fun `scalar defaults are offered as values and others are not`() {
        val schema =
            j(
                """{'properties':{'n':{'type':'integer','default':5},'b':{'type':'string','default':false},
                'o':{'default':{'a':1}},'e':{'enum':['a','b'],'enumDescriptions':['A','B'],'default':'b'}}}""",
            )
        assertEquals(listOf("5"), labels(items(schema, j("""{'n':‸}"""))))
        assertEquals(listOf("false"), labels(items(schema, j("""{'b':‸}"""))))
        assertEquals(emptyList<String>(), labels(items(schema, j("""{'o':‸}"""))))
        val e = items(schema, j("""{'e':‸}"""))
        assertEquals(listOf("b", "a"), labels(e))
        assertEquals(listOf("B", "A"), e.map { it.doc })
    }

    @Test
    fun `enum with several types and untyped additionalProperties show their detail`() {
        val schema =
            j(
                """{'properties':{'m':{'type':['string','number'],'enum':['a',1]},'f':{'additionalProperties':true},
                't':{'title':'','description':'  ','type':'string'},'h':{'description':'  '},
                'md':{'markdownDescription':'  ','description':'Fallback'}}}""",
            )
        val byLabel = items(schema, j("""{'‸'}""")).associateBy { it.label }
        assertEquals("string | number", byLabel["m"]!!.detail)
        assertNull(byLabel["f"]!!.detail)
        assertNull(byLabel["t"]!!.doc)
        assertNull(byLabel["h"]!!.doc)
        assertEquals("Fallback", byLabel["md"]!!.doc)
    }

    @Test
    fun `deprecated needs a true flag or a message string and enum needs a list`() {
        val schema =
            j(
                """{'properties':{'a':{'deprecated':false},'b':{'deprecated':true},'c':{'deprecationMessage':3},
                'd':{'deprecated':'true'},'e':{'enum':'x'}}}""",
            )
        assertEquals(listOf("a", "c", "d", "e", "b"), labels(items(schema, j("""{'‸'}"""))))
        assertEquals(emptyList<String>(), labels(items(schema, j("""{'e':‸}"""))))
    }
}
