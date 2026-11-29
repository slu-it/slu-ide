package dev.sluide.jsonschema.bundle

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

/** Which `$ref`s of a schema leave the document, and which addresses the document answers to. */
class SchemaRefsTest {
    private fun scan(
        json: String,
        base: String = "https://x.test/dir/a.json",
    ): RefScan {
        val text = json.replace("REF", "\$ref").replace("ID", "\$id").replace("DEFS", "\$defs")
        return SchemaRefs.scan(JsonMapper().readTree(text), base)
    }

    @Test
    fun `a ref is resolved against the address of the document`() {
        assertEquals(
            listOf("https://x.test/dir/b.json", "https://x.test/c.json", "https://y.test/d.json"),
            scan("""{"a":{"REF":"b.json"},"b":{"REF":"../c.json"},"c":{"REF":"https://y.test/d.json"}}""").refs,
        )
    }

    @Test
    fun `a root id is the base of the refs and an address of the document`() {
        val scan = scan("""{"ID":"https://other.test/sub/s.json","a":{"REF":"b.json"}}""")
        assertEquals(listOf("https://other.test/sub/b.json"), scan.refs)
        assertEquals(setOf("https://x.test/dir/a.json", "https://other.test/sub/s.json"), scan.ids)
    }

    @Test
    fun `a relative root id is resolved against the address`() {
        val scan = scan("""{"ID":"s.json","a":{"REF":"b.json"}}""")
        assertEquals(listOf("https://x.test/dir/b.json"), scan.refs)
        assertEquals(setOf("https://x.test/dir/a.json", "https://x.test/dir/s.json"), scan.ids)
    }

    @Test
    fun `a draft-04 root id counts, a root id that is no string does not`() {
        assertEquals(
            listOf("https://o.test/b.json"),
            scan("""{"id":"https://o.test/s.json","a":{"REF":"b.json"}}""").refs,
        )
        assertEquals(listOf("https://x.test/dir/b.json"), scan("""{"ID":7,"a":{"REF":"b.json"}}""").refs)
        assertEquals(listOf("https://x.test/dir/b.json"), scan("""{"ID":{"x":1},"a":{"REF":"b.json"}}""").refs)
        // ID wins over id when both are there.
        assertEquals(
            listOf("https://new.test/b.json"),
            scan("""{"ID":"https://new.test/s.json","id":"https://old.test/s.json","a":{"REF":"b.json"}}""").refs,
        )
    }

    @Test
    fun `refs into the document itself are not leaving it`() {
        val scan =
            scan(
                """{"a":{"REF":"#"},"b":{"REF":"#/definitions/x"},"c":{"REF":"a.json"},""" +
                    """"d":{"REF":"a.json#/definitions/x"},""" +
                    """"e":{"REF":"http://x.test/dir/a.json"},"f":{"REF":"https://X.test/dir/a.json#frag"}}""",
            )
        assertEquals(emptyList<String>(), scan.refs)
    }

    @Test
    fun `a nested id makes its own address local, relative to the root base`() {
        val scan =
            scan(
                """{"ID":"https://o.test/a.json","defs":{"d":{"ID":"d.json"},"e":{"ID":"https://p.test/e.json"}},""" +
                    """"x":{"REF":"d.json"},"y":{"REF":"https://p.test/e.json#/z"},"z":{"REF":"other.json"}}""",
            )
        assertEquals(listOf("https://o.test/other.json"), scan.refs)
        assertEquals(
            setOf(
                "https://x.test/dir/a.json",
                "https://o.test/a.json",
                "https://o.test/d.json",
                "https://p.test/e.json",
            ),
            scan.ids,
        )
    }

    @Test
    fun `a property that is named id is not an id`() {
        val scan = scan("""{"properties":{"ID":{"type":"string"}},"a":{"REF":"b.json"}}""")
        assertEquals(listOf("https://x.test/dir/b.json"), scan.refs)
        assertEquals(setOf("https://x.test/dir/a.json"), scan.ids)
    }

    @Test
    fun `refs inside arrays, nested arrays and objects in arrays are found`() {
        val scan =
            scan(
                """{"allOf":[{"REF":"1.json"},[{"REF":"2.json"}],{"x":[{"REF":"3.json"}]}],"k":[[[{"REF":"4.json"}]]]}""",
            )
        assertEquals(setOf("1", "2", "3", "4").map { "https://x.test/dir/$it.json" }.toSet(), scan.refs.toSet())
        assertEquals(4, scan.refs.size)
    }

    @Test
    fun `a ref that is no string and scalars and empty containers are skipped`() {
        val scan = scan("""{"REF":5,"a":{"REF":{"x":1}},"b":[],"c":{},"d":[1,"x",null,true],"e":{"REF":"b.json"}}""")
        assertEquals(listOf("https://x.test/dir/b.json"), scan.refs)
    }

    @Test
    fun `a ref of the root object itself counts`() {
        assertEquals(listOf("https://x.test/dir/b.json"), scan("""{"REF":"b.json"}""").refs)
    }

    @Test
    fun `the fragment is cut and the same target is listed once, in document order`() {
        val scan = scan("""{"a":{"REF":"b.json#/x"},"b":{"REF":"c.json"},"c":{"REF":"b.json#/y"}}""")
        assertEquals(listOf("https://x.test/dir/b.json", "https://x.test/dir/c.json"), scan.refs.sorted())
        assertEquals(2, scan.refs.size)
    }

    @Test
    fun `a ref that cannot be resolved is kept as it is, without its fragment`() {
        val scan = scan("""{"a":{"REF":"%zz bad#frag"},"b":{"REF":"urn:example:x#y"}}""")
        assertEquals(setOf("%zz bad", "urn:example:x"), scan.refs.toSet())
    }

    @Test
    fun `an address that cannot be resolved against leaves the refs as they are`() {
        val scan =
            scan(
                """{"ID":"https://o.test/s.json","a":{"REF":"b.json"},"c":{"REF":"#/definitions/x"}}""",
                base = "not a uri",
            )
        assertEquals(listOf("b.json"), scan.refs)
        assertEquals(setOf("not a uri"), scan.ids)
    }

    @Test
    fun `refs under enum, const, default, examples and example are data`() {
        val scan =
            scan(
                """{"enum":[{"REF":"1.json"}],"const":{"REF":"2.json"},"default":{"REF":"3.json"},""" +
                    """"examples":[{"REF":"4.json"}],"example":{"REF":"5.json"},"ID":"https://o.test/a.json","k":{"REF":"6.json"}}""",
            )
        assertEquals(listOf("https://o.test/6.json"), scan.refs)
    }

    @Test
    fun `a name under properties, definitions and the like is a name even when it looks like a keyword`() {
        val scan =
            scan(
                """{"properties":{"default":{"REF":"https://h.test/1.json"},"enum":{"REF":"https://h.test/2.json"},""" +
                    """"example":{"REF":"https://h.test/3.json"},""" +
                    """"properties":{"properties":{"default":{"REF":"https://h.test/4.json"}}}},""" +
                    """"definitions":{"const":{"REF":"https://h.test/5.json"}},""" +
                    """"DEFS":{"examples":{"REF":"https://h.test/6.json"}},""" +
                    """"patternProperties":{"^default${'$'}":{"REF":"https://h.test/7.json"}},""" +
                    """"dependentSchemas":{"default":{"REF":"https://h.test/8.json"}},""" +
                    """"dependencies":{"enum":{"REF":"https://h.test/9.json"}}}""",
            )
        assertEquals((1..9).map { "https://h.test/$it.json" }, scan.refs)
    }

    @Test
    fun `data keywords are still data inside a schema that sits under a name`() {
        val scan =
            scan(
                """{"properties":{"p":{"default":{"REF":"https://h.test/no1.json"},""" +
                    """"examples":[{"REF":"https://h.test/no2.json"}],""" +
                    """"REF":"https://h.test/yes.json"}},"default":{"properties":{"q":{"REF":"https://h.test/no3.json"}}}}""",
            )
        assertEquals(listOf("https://h.test/yes.json"), scan.refs)
    }

    @Test
    fun `a root id on plain http leaves the refs to resolve against the retrieval address`() {
        val scan =
            scan("""{"ID":"http://o.test/sub/s.json","a":{"REF":"b.json"},"c":{"REF":"http://o.test/sub/c.json"}}""")
        assertEquals(listOf("https://x.test/dir/b.json"), scan.refs.take(1))
        // The id still names the document, in the spelling every lookup uses.
        assertEquals(setOf("https://x.test/dir/a.json", "https://o.test/sub/s.json"), scan.ids)
        assertEquals(listOf("https://x.test/dir/b.json", "http://o.test/sub/c.json"), scan.refs)
    }

    @Test
    fun `a nested id under an example is no id`() {
        val scan = scan("""{"examples":[{"ID":"https://e.test/x.json"}],"a":{"REF":"https://e.test/x.json"}}""")
        assertEquals(listOf("https://e.test/x.json"), scan.refs)
    }

    @Test
    fun `a document nested very deep is scanned without a stack overflow`() {
        val depth = 400
        val json = "{\"a\":".repeat(depth) + "{\"REF\":\"b.json\"}" + "}".repeat(depth)
        assertEquals(listOf("https://x.test/dir/b.json"), scan(json).refs)
    }

    @Test
    fun `a scalar document has no refs`() {
        assertEquals(emptyList<String>(), scan("true").refs)
        assertEquals(emptyList<String>(), scan("[1,2]").refs)
    }
}
