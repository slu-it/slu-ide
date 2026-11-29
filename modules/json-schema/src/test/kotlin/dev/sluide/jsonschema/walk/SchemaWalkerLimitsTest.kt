package dev.sluide.jsonschema.walk

import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonTrees
import dev.sluide.jsonyaml.PathSegment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** The depth cap through every combinator, the reference resolution corners and the index cache. */
class SchemaWalkerLimitsTest {
    private fun titlesAt(
        schema: String,
        path: List<PathSegment> = emptyList(),
        more: Array<Pair<String, String>> = emptyArray(),
    ): List<String> {
        val (store, ref) = FakeSchemas.single(schema, *more)
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        return walker.schemasAt(path).filterNot { it.annotationOnly }.mapNotNull { it.node.get("title")?.stringValue() }
    }

    private fun nested(
        wrap: (String) -> String,
        depth: Int,
    ): String = (1..depth).fold("""{"title":"Deep"}""") { inner, _ -> wrap(inner) }

    @ParameterizedTest
    @ValueSource(strings = ["allOf", "anyOf", "oneOf", "if", "then", "else", "dependentSchemas", "dependencies"])
    fun `a chain of nested schemas ends at the depth cap in every combinator`(keyword: String) {
        val wrap: (String) -> String =
            when (keyword) {
                "allOf", "anyOf", "oneOf" -> { inner -> """{"$keyword":[$inner]}""" }
                "dependentSchemas", "dependencies" -> { inner -> """{"$keyword":{"k":$inner}}""" }
                else -> { inner -> """{"$keyword":$inner}""" }
            }
        assertEquals(listOf("Deep"), titlesAt(nested(wrap, 10)))
        assertEquals(listOf("Deep"), titlesAt(nested(wrap, 60)))
        assertEquals(emptyList<String>(), titlesAt(nested(wrap, 70)))
    }

    @Test
    fun `a chain of references stops after 64 hops`() {
        fun chain(length: Int): String {
            val defs = (0 until length).joinToString(",") { """"d$it":{"${'$'}ref":"#/definitions/d${it + 1}"}""" }
            return """{"${'$'}ref":"#/definitions/d0","definitions":{$defs,"d$length":{"title":"Deep"}}}"""
        }
        // the root is a draft-07 ref node: its own siblings are ignored, the chain is followed
        assertEquals(listOf("Deep"), titlesAt(chain(60)))
        assertEquals(emptyList<String>(), titlesAt(chain(70)))
    }

    @Test
    fun `a branch chain inside a discriminator check is bounded`() {
        val (store, ref) = FakeSchemas.single(nested({ inner -> """{"oneOf":[$inner]}""" }, 100))
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        val instance =
            JsonTrees
                .json("{}", JsonDialect.JSONC) { false }!!
                .single()
                .root
        assertEquals(
            emptyList<String>(),
            walker.schemasAt(emptyList(), instance).mapNotNull {
                it.node.get("title")?.stringValue()
            },
        )
    }

    @Test
    fun `the cap of leaves bounds a schema with thousands of branches`() {
        val branches = (0 until 5000).joinToString(",") { """{"title":"b$it"}""" }
        val titles = titlesAt("""{"anyOf":[$branches]}""")
        assertEquals(1999, titles.size)
    }

    // References

    @Test
    fun `a pointer can name an array item and uses percent escapes`() {
        val schema =
            j(
                """{'allOf':[{'title':'Zero'},{'title':'One'}],'definitions':{'a b':{'title':'Spaced'},'p+q':{'title':'Plus'}},
                'properties':{'x':{'§ref':'#/allOf/1'},'y':{'§ref':'#/definitions/a%20b'},'z':{'§ref':'#/definitions/p+q'},
                'w':{'§ref':'#/allOf/9'},'v':{'§ref':'#/allOf/x'},'u':{'§ref':'#/definitions/a b/title/deeper'}}}""",
            )
        assertEquals(listOf("One"), titlesAt(schema, listOf(PathSegment.Key("x"))))
        assertEquals(listOf("Spaced"), titlesAt(schema, listOf(PathSegment.Key("y"))))
        assertEquals(listOf("Plus"), titlesAt(schema, listOf(PathSegment.Key("z"))))
        for (name in listOf(
            "w",
            "v",
            "u",
        )) {
            assertEquals(emptyList<String>(), titlesAt(schema, listOf(PathSegment.Key(name))), name)
        }
    }

    @Test
    fun `an unknown anchor, a bad address and a missing file resolve to nothing`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'#nope'},'b':{'§ref':'a b.json'},'c':{'§ref':'missing.json#/x'},
                'd':{'§ref':'other.json#nope'},'e':{'§ref':'other.json#/nope'}}}""",
            )
        val more = arrayOf("https://x.test/other.json" to """{"title":"Other"}""")
        for (name in listOf("a", "b", "c", "d", "e")) {
            assertEquals(emptyList<String>(), titlesAt(schema, listOf(PathSegment.Key(name)), more), name)
        }
    }

    @Test
    fun `a file with another id is found at the address it was read from`() {
        val schema = j("""{'§id':'https://elsewhere.test/main.json','properties':{'a':{'§ref':'other.json'}}}""")
        val more = arrayOf("https://x.test/other.json" to """{"title":"Beside"}""")
        assertEquals(listOf("Beside"), titlesAt(schema, listOf(PathSegment.Key("a")), more))
        val preferred =
            arrayOf(
                "https://elsewhere.test/other.json" to """{"title":"ById"}""",
                "https://x.test/other.json" to """{"title":"Beside"}""",
            )
        assertEquals(listOf("ById"), titlesAt(schema, listOf(PathSegment.Key("a")), preferred))
    }

    @Test
    fun `an anchor of another file and a relative id resolve`() {
        val schema = j("""{'properties':{'a':{'§ref':'other.json#here'},'b':{'§ref':'dir/sub.json'}}}""")
        val more =
            arrayOf(
                "https://x.test/other.json" to j("""{'definitions':{'h':{'§anchor':'here','title':'Anchored'}}}"""),
                "https://x.test/dir/sub.json" to
                    j("""{'§id':'inner.json','title':'Sub','properties':{'n':{'§ref':'#/title'}}}"""),
            )
        assertEquals(listOf("Anchored"), titlesAt(schema, listOf(PathSegment.Key("a")), more))
        assertEquals(listOf("Sub"), titlesAt(schema, listOf(PathSegment.Key("b")), more))
    }

    @Test
    fun `an id that is not a string or a bad address is ignored and a ref to the root with a hash works`() {
        val schema =
            j(
                """{'§id':5,'properties':{'a':{'§ref':'#'},'b':{'§id':'ht tp://bad','title':'B'},'c':{'§anchor':7,'title':'C'}}}""",
            )
        assertEquals(emptyList<String>(), titlesAt(schema, listOf(PathSegment.Key("a"), PathSegment.Key("zzz"))))
        assertEquals(listOf("B"), titlesAt(schema, listOf(PathSegment.Key("b"))))
        assertEquals(listOf("C"), titlesAt(schema, listOf(PathSegment.Key("c"))))
    }

    @Test
    fun `at most 100 other files are loaded`() {
        val refs = (0 until 130).joinToString(",") { """'p$it':{'§ref':'f$it.json'}""" }
        val schema = j("""{'properties':{$refs}}""")
        val more = Array(130) { "https://x.test/f$it.json" to """{"title":"F$it"}""" }
        val (store, ref) = FakeSchemas.single(schema, *more)
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        val found =
            (0 until 130).count {
                walker.schemasAt(listOf(PathSegment.Key("p$it"))).any { s ->
                    s.node.has("title")
                }
            }
        assertEquals(100, found)
    }

    // The cache

    @Test
    fun `the cache keeps the most recently used 12 schemas of a store`() {
        val docs = Array(14) { "https://x.test/s$it.json" to """{"title":"S$it"}""" }
        val store = FakeSchemas.store(*docs)

        fun index(i: Int) = SchemaIndexes.of(store, FakeSchemas.ref("https://x.test/s$i.json"))!!
        val first = index(0)
        val second = index(1)
        for (i in 2..11) index(i)
        assertSame(first, index(0))
        index(12)
        assertSame(first, index(0))
        assertNotSame(second, index(1))
    }

    @Test
    fun `a schema that gives no index takes no place in the cache`() {
        val docs =
            Array(12) { "https://x.test/s$it.json" to """{"title":"S$it"}""" } + ("https://x.test/bad.json" to "[1]")
        val store = FakeSchemas.store(*docs)

        fun index(name: String) = SchemaIndexes.of(store, FakeSchemas.ref("https://x.test/$name.json"))
        val first = index("s0")
        for (i in 1..10) index("s$i")
        assertEquals(null, index("bad"))
        index("s11")
        assertSame(first, index("s0"))
    }

    @Test
    fun `two stores do not share indexes`() {
        val (storeA, ref) = FakeSchemas.single("""{"title":"A"}""")
        val (storeB, _) = FakeSchemas.single("""{"title":"A"}""")
        assertNotSame(SchemaIndexes.of(storeA, ref), SchemaIndexes.of(storeB, ref))
    }

    @Test
    fun `the depth cap is exactly 64 levels`() {
        val wrap: (String) -> String = { inner -> """{"allOf":[$inner]}""" }
        assertEquals(listOf("Deep"), titlesAt(nested(wrap, 64)))
        assertEquals(emptyList<String>(), titlesAt(nested(wrap, 65)))
    }

    @Test
    fun `siblings of a draft-07 ref are not followed down a path or used to narrow branches`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'#/definitions/t','properties':{'ignored':{'title':'No'}}}},
                'definitions':{'t':{'title':'T'}}}""",
            )
        assertEquals(emptyList<String>(), titlesAt(schema, listOf(PathSegment.Key("a"), PathSegment.Key("ignored"))))
        val narrowing =
            j(
                """{'oneOf':[{'title':'A','properties':{'t':{'const':'a'}}},
                {'§ref':'#/definitions/r','properties':{'t':{'const':'b'}}}],'definitions':{'r':{'title':'R'}}}""",
            )
        val (store, ref) = FakeSchemas.single(narrowing)
        val instance = JsonTrees.json(j("""{'t':'a'}"""), JsonDialect.JSONC) { false }!!.single().root
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        val titles =
            walker
                .schemasAt(emptyList(), instance)
                .filterNot {
                    it.annotationOnly
                }.mapNotNull { it.node.get("title")?.stringValue() }
        assertEquals(listOf("A", "R"), titles)
    }

    @Test
    fun `unevaluatedProperties applies when additionalProperties is no schema`() {
        val key = listOf(PathSegment.Key("x"))
        assertEquals(listOf("U"), titlesAt(j("""{'unevaluatedProperties':{'title':'U'}}"""), key))
        assertEquals(
            listOf("U"),
            titlesAt(j("""{'additionalProperties':true,'unevaluatedProperties':{'title':'U'}}"""), key),
        )
        assertEquals(
            listOf("A"),
            titlesAt(j("""{'additionalProperties':{'title':'A'},'unevaluatedProperties':{'title':'U'}}"""), key),
        )
        assertEquals(emptyList<String>(), titlesAt(j("""{'unevaluatedProperties':false}"""), key))
    }

    @Test
    fun `array items that are no schema give nothing`() {
        val one = listOf(PathSegment.Index(1))
        assertEquals(emptyList<String>(), titlesAt(j("""{'items':true}"""), one))
        assertEquals(emptyList<String>(), titlesAt(j("""{'items':[{'title':'T0'}],'additionalItems':false}"""), one))
        assertEquals(emptyList<String>(), titlesAt(j("""{'additionalItems':false}"""), one))
        assertEquals(listOf("Extra"), titlesAt(j("""{'additionalItems':{'title':'Extra'}}"""), one))
        assertEquals(listOf("Rest"), titlesAt(j("""{'prefixItems':[{'title':'P'}],'items':{'title':'Rest'}}"""), one))
        assertEquals(emptyList<String>(), titlesAt(j("""{'prefixItems':[{'title':'P'}]}"""), one))
        assertEquals(emptyList<String>(), titlesAt(j("""{'prefixItems':5,'items':true}"""), one))
    }

    @Test
    fun `a node reached twice at a path is listed once`() {
        val schema =
            j(
                """{'allOf':[{'§ref':'#/definitions/d'},{'§ref':'#/definitions/d'}],
                'definitions':{'d':{'properties':{'x':{'title':'X'}}}}}""",
            )
        assertEquals(listOf("X"), titlesAt(schema, listOf(PathSegment.Key("x"))))
    }

    @Test
    fun `the instance narrows branches below the root along its path`() {
        val schema =
            j(
                """{'properties':{'a':{'oneOf':[{'title':'A1','properties':{'t':{'const':'one'}}},
                {'title':'A2','properties':{'t':{'const':'two'}}}]},
                'l':{'type':'array','items':{'oneOf':[{'title':'L1','properties':{'t':{'const':'one'}}},
                {'title':'L2','properties':{'t':{'const':'two'}}}]}}}}""",
            )
        val (store, ref) = FakeSchemas.single(schema)
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        val instance =
            JsonTrees
                .json(j("""{'a':{'t':'two'},'l':[{'t':'one'},{'t':'two'}]}"""), JsonDialect.JSONC) { false }!!
                .single()
                .root

        fun titles(vararg path: PathSegment) =
            walker
                .schemasAt(path.toList(), instance)
                .filterNot {
                    it.annotationOnly
                }.mapNotNull { it.node.get("title")?.stringValue() }
        assertEquals(listOf("A2"), titles(PathSegment.Key("a")))
        assertEquals(listOf("L1"), titles(PathSegment.Key("l"), PathSegment.Index(0)))
        assertEquals(listOf("L2"), titles(PathSegment.Key("l"), PathSegment.Index(1)))
        assertEquals(listOf("L1", "L2"), titles(PathSegment.Key("l"), PathSegment.Index(2)))
    }
}
