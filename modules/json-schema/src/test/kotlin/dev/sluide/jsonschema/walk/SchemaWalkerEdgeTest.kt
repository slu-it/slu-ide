package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.store.TestHttpsServer
import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonTrees
import dev.sluide.jsonyaml.PathSegment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime

/** Corners of the walker, the index and the scope that the main tests do not reach: odd keyword types and identity. */
class SchemaWalkerEdgeTest {
    private fun key(name: String) = PathSegment.Key(name)

    private fun idx(i: Int) = PathSegment.Index(i)

    private fun titles(
        schema: String,
        path: List<PathSegment> = emptyList(),
        instance: String? = null,
        vararg more: Pair<String, String>,
        typing: Boolean = false,
    ): List<String> {
        val (store, ref) = FakeSchemas.single(schema, *more)
        val value = instance?.let { JsonTrees.json(it, JsonDialect.JSONC) { false }!!.single().root }
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        return walker.schemasAt(path, value, typing).filterNot { it.annotationOnly }.mapNotNull {
            it.node.get("title")?.stringValue()
        }
    }

    // Identity

    @Test
    fun `a node reached through two references at the root is listed once`() {
        val schema =
            j("""{'allOf':[{'§ref':'#/definitions/d'},{'§ref':'#/definitions/d'}],'definitions':{'d':{'title':'D'}}}""")
        assertEquals(listOf("D"), titles(schema))
    }

    @Test
    fun `a property schema reached by two branches is listed once`() {
        val schema =
            j(
                """{'allOf':[{'properties':{'x':{'§ref':'#/definitions/d'}}},{'properties':{'x':{'§ref':'#/definitions/d'}}}],
                'definitions':{'d':{'title':'X'}}}""",
            )
        assertEquals(listOf("X"), titles(schema, listOf(key("x"))))
    }

    // Keywords of the wrong type

    @Test
    fun `a boolean property schema and a ref that is no string give no structure`() {
        assertEquals(emptyList<String>(), titles(j("""{'properties':{'a':true}}"""), listOf(key("a"))))
        assertEquals(listOf("A"), titles(j("""{'properties':{'a':{'§ref':5,'title':'A'}}}"""), listOf(key("a"))))
    }

    @Test
    fun `the siblings of a draft-07 ref do not add allOf nodes`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'#/definitions/t','allOf':[{'title':'Sib'}]}},
                'definitions':{'t':{'title':'T'}}}""",
            )
        assertEquals(listOf("T"), titles(schema, listOf(key("a"))))
    }

    @Test
    fun `allOf as an object and dependencies as an array add nothing`() {
        assertEquals(listOf("R"), titles(j("""{'title':'R','allOf':{'title':'X'},'dependencies':['a']}""")))
    }

    @Test
    fun `prefixItems as an object is ignored`() {
        val schema = j("""{'prefixItems':{'title':'X'},'items':{'title':'Rest'}}""")
        assertEquals(listOf("Rest"), titles(schema, listOf(idx(0))))
    }

    @Test
    fun `the entry of prefixItems at an index is the one that is used`() {
        val schema = j("""{'prefixItems':[{'title':'P0'},{'title':'P1'}],'items':{'title':'Rest'}}""")
        assertEquals(listOf("P1"), titles(schema, listOf(idx(1))))
        assertEquals(listOf("Rest"), titles(schema, listOf(idx(2))))
    }

    @Test
    fun `additionalItems applies only when items is an array and a boolean entry is no schema`() {
        val tuple = j("""{'items':[true],'additionalItems':{'title':'Extra'}}""")
        assertEquals(emptyList<String>(), titles(tuple, listOf(idx(0))))
        assertEquals(listOf("Extra"), titles(tuple, listOf(idx(1))))
        val all = j("""{'items':true,'additionalItems':{'title':'Extra'}}""")
        assertEquals(emptyList<String>(), titles(all, listOf(idx(0))))
        val none = j("""{'additionalItems':{'title':'Extra'}}""")
        assertEquals(listOf("Extra"), titles(none, listOf(idx(0))))
    }

    // Discriminators

    @Test
    fun `the discriminator is read from the member of its name wherever it stands`() {
        val schema =
            j(
                """{'oneOf':[{'title':'A','properties':{'kind':{'const':'a'}}},
                {'title':'B','properties':{'kind':{'const':'b'}}}]}""",
            )
        assertEquals(listOf("B"), titles(schema, instance = j("""{'kind':'b','other':'a'}""")))
        assertEquals(listOf("B"), titles(schema, instance = j("""{'other':'a','kind':'b'}""")))
        assertEquals(listOf("B"), titles(schema, instance = j("""{'kind':'a','other':1,'kind':'b'}""")))
    }

    @Test
    fun `an empty enum and an enum with a number are no discriminator`() {
        val schema =
            j(
                """{'oneOf':[{'title':'E','properties':{'kind':{'enum':[]}}},
                {'title':'M','properties':{'kind':{'enum':['a',1]}}},
                {'title':'B','properties':{'kind':{'const':'b'}}}]}""",
            )
        assertEquals(listOf("E", "M"), titles(schema, instance = j("""{'kind':'zz'}""")))
        assertEquals(listOf("E", "M", "B"), titles(schema, instance = j("""{'kind':'b'}""")))
    }

    // The instance along the path

    @Test
    fun `a path that does not fit the instance finds no instance below`() {
        val schema =
            j(
                """{'properties':{'a':{'title':'A','items':{'title':'I'},'properties':{'b':{'title':'B',
                'oneOf':[{'title':'N','properties':{'k':{'const':'n'}}}]}}}}}""",
            )
        assertEquals(listOf("B", "N"), titles(schema, listOf(key("a"), key("b")), j("""{'a':[1]}""")))
        assertEquals(listOf("I"), titles(schema, listOf(key("a"), idx(0)), j("""{'a':{'x':1}}""")))
    }

    // Scope: legacy or not

    @Test
    fun `a schema keyword that is no string counts as a draft-07 schema and 2020-12 keeps the siblings of a ref`() {
        fun schema(declared: String) =
            j(
                """{'§schema':$declared,'definitions':{'t':{'title':'T'}},'allOf':[{'§ref':'#/definitions/t','title':'Sib'}]}""",
            )
        assertEquals(listOf("T"), titles(schema("5")))
        assertEquals(listOf("T"), titles(schema("'http://json-schema.org/draft-07/schema#'")))
        assertEquals(listOf("Sib", "T"), titles(schema("'https://json-schema.org/draft/2020-12/schema'")))
        assertEquals(listOf("Sib", "T"), titles(schema("'https://json-schema.org/draft/2019-09/schema'")))
    }

    // Index: identities and addresses

    @Test
    fun `an id that is no string is ignored`() {
        val schema = j("""{'§id':5,'properties':{'a':{'§ref':'#/definitions/t'}},'definitions':{'t':{'title':'T'}}}""")
        assertEquals(listOf("T"), titles(schema, listOf(key("a"))))
    }

    @Test
    fun `a nested resource resolves its own local pointers`() {
        val schema =
            j(
                """{'§id':'https://x.test/root.json','properties':{
                'x':{'§ref':'#/§defs/in'},
                'a':{'§id':'https://x.test/sub.json','properties':{'p':{'§ref':'#/§defs/in'}},
                'title':'Sub','§defs':{'in':{'title':'Inner'}}}},'§defs':{'in':{'title':'Outer'}}}""",
            )
        assertEquals(listOf("Outer"), titles(schema, listOf(key("x"))))
        assertEquals(listOf("Inner"), titles(schema, listOf(key("a"), key("p"))))
    }

    @Test
    fun `a root read at an opaque address follows absolute references only`() {
        val schema =
            j("""{'properties':{'abs':{'§ref':'https://x.test/b.json'},'rel':{'§ref':'b.json'}}}""")
        val b = j("""{'title':'B'}""")
        val store = FakeSchemas.store("urn:x:root" to schema, "https://x.test/b.json" to b)
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, FakeSchemas.ref("urn:x:root"))))

        fun at(name: String) = walker.schemasAt(listOf(key(name))).mapNotNull { it.node.get("title")?.stringValue() }
        assertEquals(listOf("B"), at("abs"))
        assertEquals(emptyList<String>(), at("rel"))
    }

    @Test
    fun `a file whose id differs from its address is the same node however it is named`() {
        val root =
            j(
                """{'§id':'https://other.test/root.json','allOf':[{'§ref':'https://x.test/b.json'},{'§ref':'b.json'}]}""",
            )
        val b = j("""{'title':'B'}""")
        assertEquals(listOf("B"), titles(root, emptyList(), null, "https://x.test/b.json" to b))
    }

    // Index cache

    @Test
    fun `a ref without an address resolves relative references against its id`() {
        val schema = j("""{'properties':{'a':{'§ref':'b.json'}}}""")
        val store =
            FakeSchemas.store("https://x.test/root.json" to schema, "https://x.test/b.json" to j("""{'title':'B'}"""))
        val ref = SchemaRef("https://x.test/root.json", "Fake", null, SchemaOrigin.BUNDLED)
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        assertEquals(
            listOf("B"),
            walker.schemasAt(listOf(key("a"))).mapNotNull { it.node.get("title")?.stringValue() },
        )
    }

    @Test
    fun `a draft-04 id opens a resource like a dollar id`() {
        val schema =
            j(
                """{'properties':{'a':{'id':'https://x.test/sub.json','definitions':{'in':{'title':'Inner'}},
                'properties':{'p':{'§ref':'#/definitions/in'}}},'b':{'§ref':'https://x.test/sub.json'}},
                'definitions':{'in':{'title':'Outer'}}}""",
            )
        assertEquals(listOf("Inner"), titles(schema, listOf(key("a"), key("p"))))
        assertEquals(listOf("Inner"), titles(schema, listOf(key("b"), key("p"))))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["enum", "const", "default", "examples"])
    fun `an id or anchor inside a value is data and registers nothing`(keyword: String) {
        val data =
            """{'i':{'§id':'https://x.test/real.json','title':'Shadow'},'n':{'§anchor':'x','title':'ShadowAnchor'}}"""
        val value = if (keyword == "enum" || keyword == "examples") "[$data]" else data
        val schema =
            j("""{'properties':{'a':{'§ref':'#x'},'b':{'§ref':'https://x.test/real.json'}},'$keyword':$value}""")
        val real = "https://x.test/real.json" to j("""{'title':'Real'}""")
        assertEquals(emptyList<String>(), titles(schema, listOf(key("a")), null, real))
        assertEquals(listOf("Real"), titles(schema, listOf(key("b")), null, real))
    }

    @Test
    fun `a property named like a data keyword is still a schema position`() {
        val schema =
            j(
                """{'properties':{'a':{'§ref':'#x'},'default':{'§anchor':'x','title':'Found'},
                'enum':{'properties':{'deep':{'§anchor':'y','title':'Deep'}}},'b':{'§ref':'#y'}}}""",
            )
        assertEquals(listOf("Found"), titles(schema, listOf(key("a"))))
        assertEquals(listOf("Deep"), titles(schema, listOf(key("b"))))
    }

    private fun leaves(
        schema: String,
        path: List<PathSegment> = emptyList(),
    ): List<SchemaScope> {
        val (store, ref) = FakeSchemas.single(schema)
        return SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref))).schemasAt(path)
    }

    @Test
    fun `a node that is no object is no schema`() {
        assertEquals(0, leaves(j("""{'properties':{'a':true}}"""), listOf(key("a"))).size)
        assertEquals(0, leaves(j("""{'properties':{'a':[{'title':'T'}]}}"""), listOf(key("a"))).size)
        assertEquals(1, leaves(j("""{'allOf':[true,5,'x',{'title':'T'}]}""")).size - 1)
    }

    @Test
    fun `allOf as an object and dependentSchemas or dependencies as an array hold no schemas`() {
        val schema =
            j(
                """{'title':'R','allOf':{'k':{'title':'X'}},'dependentSchemas':[{'title':'Y'}],
                'dependencies':[{'title':'Z'}]}""",
            )
        assertEquals(listOf("R"), titles(schema))
    }

    @Test
    fun `a discriminator needs a string const or an enum list and a member that is a string`() {
        val schema =
            j(
                """{'oneOf':[{'title':'A','properties':{'kind':{'const':'a'}}},
                {'title':'O','properties':{'kind':{'enum':{'x':'o'}}}},
                {'title':'B','properties':{'kind':{'const':'b'}}}]}""",
            )
        // an enum that is no list is no discriminator; a missing or non-scalar member does not narrow
        assertEquals(listOf("O"), titles(schema, instance = j("""{'kind':'zz'}""")))
        assertEquals(listOf("A", "O", "B"), titles(schema, instance = j("""{}""")))
        assertEquals(listOf("A", "O", "B"), titles(schema, instance = j("""{'kind':{'x':1}}""")))
        assertEquals(listOf("A", "O", "B"), titles(schema, instance = j("""{'kind':['a']}""")))
    }

    @Test
    fun `the typed key is skipped only in the object that holds it`() {
        val inner =
            j(
                """{'oneOf':[{'properties':{'kind':{'title':'KA','const':'a'}}},
                {'properties':{'kind':{'title':'KB','const':'b'}}}]}""",
            )
        val schema =
            j("""{'oneOf':[{'properties':{'kind':{'const':'a'},'o':""") + inner +
                j(
                    """}},{'properties':{'kind':{'const':'b'},'o':{'properties':{'kind':{'title':'KC','const':'c'}}}}}]}""",
                )
        val instance = j("""{'kind':'a','o':{'kind':'a'}}""")
        val path = listOf(key("o"), key("kind"))
        assertEquals(listOf("KA", "KB"), titles(schema, path, instance, typing = true))
        // three levels down
        val wrapped = j("""{'properties':{'x':""") + schema + "}}"
        assertEquals(
            listOf("KA", "KB"),
            titles(wrapped, listOf(key("x")) + path, j("""{'x':""") + instance + "}", typing = true),
        )
    }

    @Test
    fun `a nested id in an array item registers and a draft-04 id or a dollar id wins over the other`() {
        val schema =
            j(
                """{'allOf':[{'§id':'https://x.test/in.json','title':'In'}],
                'properties':{'a':{'§ref':'https://x.test/in.json'},
                'b':{'§id':'https://x.test/b1.json','id':'https://x.test/b2.json','title':'B1'},
                'c':{'§ref':'https://x.test/b2.json'},'d':{'§ref':'https://x.test/b1.json'},
                'n':{'id':5,'title':'N'}}}""",
            )
        assertEquals(listOf("In"), titles(schema, listOf(key("a"))))
        assertEquals(listOf("B1"), titles(schema, listOf(key("d"))))
        assertEquals(emptyList<String>(), titles(schema, listOf(key("c"))))
        assertEquals(listOf("N"), titles(schema, listOf(key("n"))))
    }

    @Test
    fun `an opaque root resolves its local references and an id makes its relative ones resolve`() {
        val local = j("""{'properties':{'a':{'§ref':'#/definitions/t'}},'definitions':{'t':{'title':'T'}}}""")
        val walker =
            SchemaWalker(
                checkNotNull(SchemaIndexes.of(FakeSchemas.store("urn:x:root" to local), FakeSchemas.ref("urn:x:root"))),
            )
        assertEquals(listOf("T"), walker.schemasAt(listOf(key("a"))).mapNotNull { it.node.get("title")?.stringValue() })
        val identified =
            j("""{'§id':'https://x.test/root.json','properties':{'p':{'§ref':'b.json'}}}""")
        val store = FakeSchemas.store("urn:x:id" to identified, "https://x.test/b.json" to j("""{'title':'B'}"""))
        val other = SchemaWalker(checkNotNull(SchemaIndexes.of(store, FakeSchemas.ref("urn:x:id"))))
        assertEquals(listOf("B"), other.schemasAt(listOf(key("p"))).mapNotNull { it.node.get("title")?.stringValue() })
    }

    @Test
    fun `a file that another name loaded is found under every name`() {
        val root =
            j(
                """{'§id':'https://other.test/root.json','allOf':[{'§ref':'https://x.test/b.json'}],
                'properties':{'p':{'§ref':'b.json'}}}""",
            )
        val b = j("""{'title':'B'}""")
        assertEquals(listOf("B"), titles(root, listOf(key("p")), null, "https://x.test/b.json" to b))
    }

    @Test
    fun `a ref with a catalog id reads its relative references against its address`() {
        val schema = j("""{'properties':{'a':{'§ref':'b.json'}}}""")
        val store =
            FakeSchemas.store("https://x.test/root.json" to schema, "https://x.test/b.json" to j("""{'title':'B'}"""))
        val ref = SchemaRef("catalog:fake", "Fake", "https://x.test/root.json", SchemaOrigin.BUNDLED)
        val walker = SchemaWalker(checkNotNull(SchemaIndexes.of(store, ref)))
        assertEquals(
            listOf("B"),
            walker.schemasAt(listOf(key("a"))).mapNotNull { it.node.get("title")?.stringValue() },
        )
    }

    @Test
    fun `an items array that ends gives nothing and a property without discriminator does not narrow`() {
        val tuple = j("""{'items':[{'title':'T0'}]}""")
        assertEquals(emptyList<String>(), titles(tuple, listOf(idx(1))))
        val plain =
            j(
                """{'oneOf':[{'title':'A','properties':{'x':{'type':'string'},'kind':{'const':'a'}}},
                {'title':'B','properties':{'y':{}}}]}""",
            )
        assertEquals(listOf("A", "B"), titles(plain, instance = j("""{'x':'s','y':1,'kind':'a'}""")))
    }

    @Test
    fun `an id that is no address for relative references leaves them unresolved`() {
        val schema = j("""{'§id':'urn:x:y','properties':{'p':{'§ref':'b.json'}}}""")
        assertEquals(
            emptyList<String>(),
            titles(schema, listOf(key("p")), null, "https://x.test/b.json" to j("""{'title':'B'}""")),
        )
    }

    @Test
    fun `an index is reused until the store generation changes and then built from the new text`(
        @TempDir cache: Path,
    ) {
        TestHttpsServer().use { server ->
            server.json("/s.json", j("""{'title':'one'}"""))
            val store = FakeSchemas.storeAt(cache, server::client)
            val ref = SchemaRef("catalog:T", "T", server.base + "/s.json", SchemaOrigin.NOT_AVAILABLE)
            assertNull(SchemaIndexes.of(store, ref))
            store.download(ref) { false }
            val first = checkNotNull(SchemaIndexes.of(store, ref))
            assertSame(first, SchemaIndexes.of(store, ref))
            assertEquals(
                "one",
                first.rootScope.node
                    .get("title")
                    .stringValue(),
            )

            server.json("/s.json", j("""{'title':'two'}"""))
            store.download(ref) { false }
            val second = checkNotNull(SchemaIndexes.of(store, ref))
            assertNotSame(first, second)
            assertEquals(
                "two",
                second.rootScope.node
                    .get("title")
                    .stringValue(),
            )
        }
    }

    @Test
    fun `a part downloaded after a failed lookup is found once the generation changed`(
        @TempDir cache: Path,
    ) {
        TestHttpsServer().use { server ->
            val part = server.base + "/part.json"
            val root = j("""{'properties':{'a':{'§ref':'$part'}}}""")
            val store = FakeSchemas.storeAt(cache, server::client, "https://x.test/root.json" to root)
            val rootRef = FakeSchemas.ref("https://x.test/root.json")

            fun titles() =
                SchemaWalker(checkNotNull(SchemaIndexes.of(store, rootRef)))
                    .schemasAt(listOf(key("a")))
                    .mapNotNull { it.node.get("title")?.stringValue() }
            assertEquals(emptyList<String>(), titles())
            server.json("/part.json", j("""{'title':'Part'}"""))
            store.download(SchemaRef("catalog:P", "P", part, SchemaOrigin.NOT_AVAILABLE)) { false }
            assertEquals(listOf("Part"), titles())
        }
    }

    @Test
    fun `an edited local schema file gets a new index by its size or its time`(
        @TempDir cache: Path,
    ) {
        val file = cache.resolve("local.json")
        Files.writeString(file, """{"title":"one"}""")
        val ref = SchemaRef("file:$file", "local.json", null, SchemaOrigin.LOCAL_FILE)
        val store = FakeSchemas.store()
        val first = checkNotNull(SchemaIndexes.of(store, ref))
        assertSame(first, SchemaIndexes.of(store, ref))
        // another size
        Files.writeString(file, """{"title":"three"}""")
        val second = checkNotNull(SchemaIndexes.of(store, ref))
        assertNotSame(first, second)
        assertEquals(
            "three",
            second.rootScope.node
                .get("title")
                .stringValue(),
        )
        // the same size, another time
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_000_000L))
        val third = checkNotNull(SchemaIndexes.of(store, ref))
        assertNotSame(second, third)
        Files.writeString(file, """{"title":"fives"}""")
        Files.setLastModifiedTime(file, FileTime.fromMillis(2_000_000L))
        val fourth = checkNotNull(SchemaIndexes.of(store, ref))
        assertNotSame(third, fourth)
        assertEquals(
            "fives",
            fourth.rootScope.node
                .get("title")
                .stringValue(),
        )
    }

    @Test
    fun `the text is not read again for an index that is cached`() {
        val (store, files) = FakeSchemas.mutableStore("https://x.test/root.json" to j("""{'title':'one'}"""))
        val ref = FakeSchemas.ref("https://x.test/root.json")
        val first = checkNotNull(SchemaIndexes.of(store, ref))
        files["f0.json"] = j("""{'title':'two'}""")
        // the text behind a cached index is not read again, so a change that bumps no generation is not seen
        assertSame(first, SchemaIndexes.of(store, ref))
    }

    @Test
    fun `an id annotation of a 2020-12 schema opens no resource`() {
        val schema =
            j(
                """{'§schema':'https://json-schema.org/draft/2020-12/schema',
                'properties':{'a':{'id':'https://x.test/sub.json','§defs':{'in':{'title':'Inner'}},
                'properties':{'p':{'§ref':'#/§defs/in'}}},'b':{'§ref':'https://x.test/sub.json'}},
                '§defs':{'in':{'title':'Outer'}}}""",
            )
        assertEquals(listOf("Outer"), titles(schema, listOf(key("a"), key("p"))))
        assertEquals(emptyList<String>(), titles(schema, listOf(key("b"))))
    }
}
