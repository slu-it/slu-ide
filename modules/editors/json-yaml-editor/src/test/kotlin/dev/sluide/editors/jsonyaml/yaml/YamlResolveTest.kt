package dev.sluide.editors.jsonyaml.yaml

import org.yaml.snakeyaml.Yaml
import kotlin.system.measureTimeMillis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YamlResolveTest {
    private fun resolve(
        text: String,
        budget: Int = YamlRenderer.MAX_NODES,
    ): ParsedYaml = YamlResolve.resolve(YamlParser.parse(text, YamlRenderer.MAX_NODES), budget)

    /**
     * The values of [node] compactly: `{a: 1, b: [x]}`, an alias `*a`, a recursive one `*a!`; with [marks] a node that
     * replaced an alias reads `<name` after it, an entry that was merged in `<name` after its key.
     */
    private fun dump(
        node: YamlNode?,
        marks: Boolean = false,
    ): String {
        val text =
            when (node) {
                null -> {
                    "?"
                }

                is YamlScalar -> {
                    node.value
                }

                is YamlAlias -> {
                    "*" + node.name + if (node.recursive) "!" else ""
                }

                is YamlSequence -> {
                    node.items.joinToString(", ", "[", "]") { dump(it, marks) }
                }

                is YamlMapping -> {
                    node.entries.joinToString(", ", "{", "}") {
                        val origin = if (marks) it.origin?.let { name -> "<$name" }.orEmpty() else ""
                        dump(it.key, marks) + origin + ": " + dump(it.value, marks)
                    }
                }
            }
        return text + if (marks) node?.origin?.let { "<$it" }.orEmpty() else ""
    }

    private fun root(
        text: String,
        marks: Boolean = false,
    ) = dump(resolve(text).documents.first().root, marks)

    /** The value of the [index]th entry of the root mapping of [text]'s first document, resolved. */
    private fun value(
        text: String,
        index: Int,
    ): YamlNode? = (resolve(text).documents.first().root as YamlMapping).entries[index].value

    private fun count(node: YamlNode?): Int =
        when (node) {
            null -> 0
            is YamlMapping -> 1 + node.entries.sumOf { count(it.key) + count(it.value) }
            is YamlSequence -> 1 + node.items.sumOf { count(it) }
            else -> 1
        }

    private fun count(parsed: ParsedYaml) = parsed.documents.sumOf { count(it.root) }

    @Test
    fun `a text without aliases resolves to itself`() {
        assertEquals("{a: 1, b: [x, y]}", root("a: 1\nb: [x, y]\n"))
    }

    @Test
    fun `an alias of a scalar is replaced by a copy, marked with its alias`() {
        assertEquals("{a: 1, b: 1}", root("a: &x 1\nb: *x\n"))
        assertEquals("{a: 1, b: 1<x}", root("a: &x 1\nb: *x\n", marks = true))
    }

    @Test
    fun `an alias of a mapping and of a sequence is replaced by a copy`() {
        assertEquals("{m: {k: v}, c: {k: v}}", root("m: &m {k: v}\nc: *m\n"))
        assertEquals("{s: [1, 2], c: [1, 2], d: [[1, 2]]}", root("s: &s [1, 2]\nc: *s\nd: [*s]\n"))
    }

    @Test
    fun `the anchor stays where it is defined, copies drop it and keep the tag`() {
        val map = resolve("a: &x !!str 1\nb: *x\n").documents.first().root as YamlMapping

        assertEquals(listOf("&x", "!!str"), map.entries[0].value?.properties)
        assertEquals(listOf("!!str"), map.entries[1].value?.properties)
    }

    @Test
    fun `only copied nodes are flagged, every node inside a copy`() {
        val map = resolve("m: &m {k: [v]}\nc: *m\n").documents.first().root as YamlMapping
        val written = map.entries[0].value as YamlMapping
        val copy = map.entries[1].value as YamlMapping
        val inner = copy.entries[0].value as YamlSequence

        assertFalse(written.copied)
        assertNull(written.origin)
        assertFalse(map.entries[1].copied)
        assertTrue(copy.copied && copy.entries[0].copied && copy.entries[0].key.copied && inner.copied)
        assertTrue(inner.items[0].copied)
        assertEquals("m", copy.origin)
        assertNull(inner.origin)
    }

    @Test
    fun `a copy sits at the line and offset of its alias`() {
        val text = "a: &x\n  k: [v]\nb: *x\n"
        val copy = value(text, 1) as YamlMapping
        val key = copy.entries[0].key
        val inner = copy.entries[0].value as YamlSequence
        val nodes = listOf(copy, key, inner, inner.items[0])
        val at = text.indexOf("*x")

        assertEquals(listOf(2, 2, 2, 2), nodes.map { it.line })
        assertEquals(listOf(at, at, at, at), nodes.map { it.offset })
        assertEquals(at, inner.items[0].itemStart)
    }

    @Test
    fun `an item copy starts at the dash of its alias item`() {
        val text = "a: &x [1]\nb:\n  - *x\n"
        val copy = ((value(text, 1) as YamlSequence).items[0])

        assertEquals(text.indexOf("- *x"), copy.itemStart)
        assertEquals(text.indexOf("*x"), copy.offset)
    }

    @Test
    fun `a merge brings the entries of the aliased mapping in place of its key, marked`() {
        val text = "base: &base {x: 1, y: 2}\nd:\n  <<: *base\n  z: 3\n"

        assertEquals("{base: {x: 1, y: 2}, d: {x<base: 1, y<base: 2, z: 3}}", root(text, marks = true))
    }

    @Test
    fun `merged entries are flagged copied, sit at the alias and keep the order of the merge`() {
        val text = "base: &base {x: 1}\nd:\n  a: 0\n  <<: *base\n  z: 3\n"
        val map = value(text, 1) as YamlMapping

        assertEquals(listOf("a", "x", "z"), map.entries.map { (it.key as YamlScalar).value })
        assertEquals(listOf(false, true, false), map.entries.map { it.copied })
        assertEquals(listOf(null, "base", null), map.entries.map { it.origin })
        val merged = map.entries[1]
        assertEquals(text.indexOf("*base"), merged.key.offset)
        assertEquals(3, merged.key.line)
        assertEquals(3, merged.value?.line)
        assertTrue(merged.key.copied && merged.value?.copied == true)
    }

    @Test
    fun `local keys win over merged ones, wherever they stand`() {
        val text = "b: &b {x: 1, y: 2}\nd:\n  x: local\n  <<: *b\n  y: later\n"

        assertEquals("{x: local, y: later}", dump(value(text, 1)))
    }

    @Test
    fun `in a merged sequence earlier mappings win over later ones`() {
        val text = "a: &a {x: a, y: a}\nb: &b {x: b, y: b, z: b}\nd:\n  <<: [*a, *b]\n"

        assertEquals("{x<a: a, y<a: a, z<b: b}", dump(value(text, 2), marks = true))
    }

    @Test
    fun `a merged sequence lists its mappings in order and marks each entry with its own alias`() {
        val text = "a: &a {x: 1}\nb: &b {z: 2}\nd:\n  <<: [*b, *a]\n"

        assertEquals("{z<b: 2, x<a: 1}", dump(value(text, 2), marks = true))
    }

    @Test
    fun `a mapping merged in brings its own merges, its local keys over its merged ones`() {
        val text = "a: &a {x: a, y: a}\nm: &m {<<: *a, y: m, w: m}\nd:\n  <<: *m\n  w: d\n"

        assertEquals("{x<m: a, y<m: m, w: d}", dump(value(text, 2), marks = true))
    }

    @Test
    fun `keys are the same where SnakeYAML's composer makes them the same`() {
        // Each: the text, how many keys d has. The count is the oracle's (SnakeYAML loads the same text).
        val cases =
            listOf(
                "b: &b {\"x\": q, y: 1}\nd:\n  <<: *b\n  x: local\n" to 2,
                "b: &b {\"on\": q}\nd:\n  <<: *b\n  on: local\n" to 2,
                "b: &b {on: q}\nd:\n  <<: *b\n  on: local\n" to 1,
                "b: &b {\"1\": q}\nd:\n  <<: *b\n  1: local\n" to 2,
                "b: &b {!!str on: q}\nd:\n  <<: *b\n  \"on\": local\n" to 1,
                "b: &b {x: q}\nd:\n  <<: *b\n  !!str x: local\n" to 1,
                "b: &b {x: q}\nd:\n  <<: *b\n  !<tag:yaml.org,2002:str> x: local\n" to 1,
            )

        for ((text, keys) in cases) {
            val oracle = (Yaml().load<Map<String, Any>>(text)["d"] as Map<*, *>).size
            assertEquals(keys, oracle, "SnakeYAML on $text")
            assertEquals(keys, (value(text, 1) as YamlMapping).entries.size, text)
        }
    }

    @Test
    fun `a local tag makes another key than none, a verbatim tag the same as its short form`() {
        fun keys(
            merged: String,
            local: String,
        ) = (value("b: &b {$merged: q}\nd:\n  <<: *b\n  $local: local\n", 1) as YamlMapping).entries.size

        assertEquals(2, keys("!local x", "x"))
        assertEquals(1, keys("!local x", "!<!local> x"))
        assertEquals(1, keys("!<!local> x", "!local x"))
    }

    @Test
    fun `keys of another spelling are other keys, unlike in SnakeYAML where their values decide`() {
        for ((merged, local) in listOf("0x1F" to "31", "yes" to "true")) {
            val text = "b: &b {$merged: q}\nd:\n  <<: *b\n  $local: local\n"

            assertEquals(2, (value(text, 1) as YamlMapping).entries.size, text)
        }
    }

    @Test
    fun `a quoted key that a local plain key overrides is left out`() {
        val text = "b: &b {\"x\": q, y: 1}\nd:\n  <<: *b\n  x: local\n"

        assertEquals("{y<b: 1, x: local}", dump(value(text, 1), marks = true))
    }

    @Test
    fun `collection keys are never overridden, unlike in SnakeYAML where equal ones are one key`() {
        val text = "b: &b {? [1] : q}\nd:\n  <<: *b\n  ? [1]\n  : local\n"

        assertEquals("{[1]: q, [1]: local}", dump(value(text, 1)))
    }

    @Test
    fun `a merge value that is no alias of a mapping stays as written`() {
        assertEquals("{<<: 5}", root("<<: 5\n"))
        assertEquals("{s: 1, d: {<<: *s}}", root("s: &s 1\nd:\n  <<: *s\n"))
        assertEquals("{<<: *nope}", root("<<: *nope\n"))
    }

    @Test
    fun `a merge sequence with an item that is no alias of a mapping stays as written, aliases in it too`() {
        val merge = value("m: &m {x: 1}\nd:\n  <<: [*m, 5]\n", 1) as YamlMapping

        assertEquals("{<<: [*m, 5]}", dump(merge))
        assertFalse(merge.entries.single().copied)
        assertFalse(
            merge.entries
                .single()
                .value!!
                .copied,
        )
    }

    @Test
    fun `a merge value that is another shape stays as written, aliases in it too`() {
        assertEquals("{a: 1, d: {<<: {x: *a}}}", root("a: &a 1\nd:\n  <<: {x: *a}\n"))
    }

    @Test
    fun `a quoted or tagged double angle key is no merge`() {
        assertEquals("{<<: {x: 1}}", dump(value("m: &m {x: 1}\nd:\n  \"<<\": *m\n", 1)))
        assertEquals("{<<: {x: 1}}", dump(value("m: &m {x: 1}\nd:\n  !!str <<: *m\n", 1)))
    }

    @Test
    fun `aliases inside a copy are replaced too, each marked with its own alias`() {
        val text = "a: &a [1]\nb: &b [*a]\nc: *b\n"

        assertEquals("{a: [1], b: [[1]<a], c: [[1]<a]<b}", root(text, marks = true))
    }

    @Test
    fun `aliases bind to the definition read last before them`() {
        assertEquals("{a: 1, b: 1, c: 2, d: 2}", root("a: &x 1\nb: *x\nc: &x 2\nd: *x\n"))
    }

    @Test
    fun `an anchor does not reach into the next document`() {
        val docs = resolve("a: &x 1\n---\nb: *x\n---\nc: &x 2\nd: *x\n").documents

        assertEquals(listOf("{a: 1}", "{b: *x}", "{c: 2, d: 2}"), docs.map { dump(it.root) })
    }

    @Test
    fun `an alias of an anchor defined after it stays as written`() {
        assertEquals("{a: *x, b: 1}", root("a: *x\nb: &x 1\n"))
    }

    @Test
    fun `an alias inside the node it refers to stays an alias, marked recursive`() {
        assertEquals("{a: [1, *a!]}", root("a: &a [1, *a]\n"))
        assertEquals("{a: {k: *a!}, b: {k: *a!}}", root("a: &a\n  k: *a\nb: *a\n"))
    }

    @Test
    fun `an alias that leads back through another alias stays an alias, marked recursive`() {
        val text = "x: &x\n  y: &y\n    z: *x\n  w: *y\n"

        assertEquals("{x: {y: {z: *x!}, w: {z: *x!}}}", root(text))
    }

    @Test
    fun `a merge of the mapping it stands in stays as written, marked recursive`() {
        assertEquals("{a: {<<: *a!}}", root("a: &a\n  <<: *a\n"))
    }

    @Test
    fun `an anchor is only recursive while it is being expanded`() {
        val text = "a: &a [1]\nb: &b [*a]\nc: [*b, *b]\n"

        assertEquals("{a: [1], b: [[1]], c: [[[1]], [[1]]]}", root(text))
    }

    @Test
    fun `an alias counts as a node when it stays, a replaced one does not`() {
        assertEquals(5, count(resolve("a: &a [1, *a]\n")))
        assertEquals(5, count(resolve("a: &x 1\nb: *x\n")))
    }

    @Test
    fun `a bomb ends at the node cap, with a note, fast`() {
        val rows =
            (1..9).joinToString("") { level ->
                val items = (1..9).joinToString(", ") { if (level == 1) "x" else "*l${level - 1}" }
                "l$level: &l$level [$items]\n"
            }
        val parsed = YamlParser.parse(rows, YamlRenderer.MAX_NODES)
        lateinit var resolved: ParsedYaml

        val millis = measureTimeMillis { resolved = YamlResolve.resolve(parsed, YamlRenderer.MAX_NODES) }

        assertTrue(resolved.truncated)
        assertNull(resolved.error)
        assertEquals(YamlRenderer.MAX_NODES, count(resolved))
        assertTrue(millis < 1000, "took $millis ms")
    }

    @Test
    fun `a text that fits the budget exactly is not cut, one node less cuts it`() {
        val text = "a: &x 1\nb: *x\n"

        assertFalse(resolve(text, 5).truncated)
        assertTrue(resolve(text, 4).truncated)
        assertEquals(4, count(resolve(text, 4)))
    }

    @Test
    fun `the cap holds for all documents together`() {
        val resolved = resolve("a: 1\n---\nb: [2, 3]\n---\nc: 4\n", 6)

        assertTrue(resolved.truncated)
        assertEquals(6, count(resolved))
        assertEquals(2, resolved.documents.size)
    }

    @Test
    fun `merges of a large mapping are bounded by the cap, even where every entry is overridden`() {
        val base = (1..20_000).joinToString("") { "k$it: 1\n" }
        val merges = (1..10_000).joinToString("") { "m$it:\n  <<: *base\n" }
        val parsed = YamlParser.parse("base: &base\n" + base.prependIndent("  ") + merges, YamlRenderer.MAX_NODES)
        lateinit var resolved: ParsedYaml

        val millis = measureTimeMillis { resolved = YamlResolve.resolve(parsed, YamlRenderer.MAX_NODES) }

        assertFalse(parsed.truncated)
        assertTrue(resolved.truncated)
        assertTrue(count(resolved) <= YamlRenderer.MAX_NODES)
        assertTrue(millis < 1000, "took $millis ms")
    }

    @Test
    fun `a long chain of merges ends with an error instead of overflowing the stack`() {
        val chain =
            (1..2000).joinToString("") { i ->
                if (i == 1) "m1: &m1 {k1: 1}\n" else "m$i: &m$i {<<: *m${i - 1}, k$i: 1}\n"
            }

        assertTrue(resolve(chain).error?.contains("nested deeper than ${YamlParser.MAX_DEPTH} levels") == true)
    }

    @Test
    fun `nesting that copies pile up past the depth limit is an error`() {
        val levels = YamlParser.MAX_DEPTH - 5
        val deep = "[".repeat(levels) + "1" + "]".repeat(levels)
        val resolved = resolve("a: &a $deep\nb: [[[[[[[[[[*a]]]]]]]]]]\n")

        assertTrue(resolved.error?.contains("nested deeper than ${YamlParser.MAX_DEPTH} levels") == true)
        assertFalse(resolved.truncated)
    }

    @Test
    fun `an error or cut of the parse is kept`() {
        val failed = YamlResolve.resolve(YamlParser.parse("a: &x 1\nb: *x\nc: [\n", 100), 100)
        val cut = YamlResolve.resolve(YamlParser.parse("a: &x 1\nb: *x\n", 2), 100)

        assertTrue(failed.error != null)
        assertTrue(dump(failed.documents.first().root).startsWith("{a: 1, b: 1"))
        assertTrue(cut.truncated)
    }

    @Test
    fun `directives and markers of the documents are kept`() {
        val docs = resolve("%YAML 1.1\n---\na: 1\n---\n").documents

        assertEquals(listOf(listOf("%YAML 1.1"), emptyList()), docs.map { it.directives })
        assertEquals(listOf(true, true), docs.map { it.explicit })
    }

    /** Whether [a] and [b] are the same node in every field the layout reads. */
    private fun same(
        a: YamlNode?,
        b: YamlNode?,
    ): Boolean {
        if (a == null || b == null) return a == b
        val common =
            a::class == b::class && a.properties == b.properties && a.line == b.line && a.offset == b.offset &&
                a.itemStart == b.itemStart && a.copied == b.copied && a.origin == b.origin
        return common &&
            when (a) {
                is YamlScalar -> {
                    val o = b as YamlScalar
                    a.style == o.style && a.value == o.value && a.lines == o.lines && a.breaks == o.breaks &&
                        a.valueLine == o.valueLine
                }

                is YamlAlias -> {
                    (b as YamlAlias).name == a.name && !b.recursive
                }

                is YamlSequence -> {
                    val o = b as YamlSequence
                    a.dashColumn == o.dashColumn && a.items.size == o.items.size &&
                        a.items.indices.all { same(a.items[it], o.items[it]) }
                }

                is YamlMapping -> {
                    val o = b as YamlMapping
                    a.entries.size == o.entries.size &&
                        a.entries.indices.all {
                            val x = a.entries[it]
                            val y = o.entries[it]
                            !y.copied && y.origin == null && same(x.key, y.key) && same(x.value, y.value)
                        }
                }
            }
    }

    @Test
    fun `a text without aliases keeps every field of its nodes`() {
        val text = YamlFixtures.kubernetes + "---\n" + YamlFixtures.blocks + "---\n" + YamlFixtures.sequences
        val parsed = YamlParser.parse(text, YamlRenderer.MAX_NODES)
        val resolved = YamlResolve.resolve(parsed, YamlRenderer.MAX_NODES)

        assertEquals(parsed.documents.size, resolved.documents.size)
        parsed.documents.indices.forEach {
            assertTrue(same(parsed.documents[it].root, resolved.documents[it].root), "document $it")
        }
    }

    @Test
    fun `a document keeps its marker line`() {
        val docs = resolve("a: 1\n---\nb: 2\n").documents

        assertEquals(listOf(null, 1), docs.map { if (it.explicit) it.line else null })
        assertEquals(listOf(0, 1), docs.map { it.line })
    }

    @Test
    fun `a document the cap cut before its root has none`() {
        val resolved = YamlResolve.resolve(YamlParser.parse("a: 1", 0), 10)

        assertNull(resolved.documents.single().root)
    }

    @Test
    fun `an anchor on a key is found by an alias after it`() {
        assertEquals("{a: 1, b: a}", root("&k a: 1\nb: *k\n"))
    }

    @Test
    fun `an alias key stays as written, in a copy too, at the alias that asked for the copy`() {
        assertEquals("{a: 1, *a: v}", root("a: &a 1\n*a : v\n"))
        val text = "a: &a 1\nm: &m\n  *a : v\nc: *m\n"
        val copy = value(text, 2) as YamlMapping
        val key = copy.entries.single().key as YamlAlias

        assertEquals("a", key.name)
        assertTrue(key.copied)
        assertEquals(text.indexOf("*m"), key.offset)
        assertEquals(3, key.line)
    }

    @Test
    fun `an alias that stays in a copy is flagged, at its alias, and keeps its place in a written text`() {
        val text = "a: &a [*nope, *a]\nc: *a\n"
        val written = (value(text, 0) as YamlSequence).items
        val copied = (value(text, 1) as YamlSequence).items

        assertEquals(listOf(false, false), written.map { it.copied })
        assertEquals(listOf(text.indexOf("*nope"), text.indexOf("*a]")), written.map { it.offset })
        assertEquals(listOf(true, true), copied.map { it.copied })
        assertEquals(List(2) { text.lastIndexOf("*a") }, copied.map { it.offset })
        assertEquals(List(2) { 1 }, copied.map { it.line })
        assertEquals(listOf(false, true), copied.map { (it as YamlAlias).recursive })
    }

    @Test
    fun `an alias that stays has the item start of its own text`() {
        val text = "a: &a 1\ns:\n  - *nope\n  - *a\n"
        val items = (value(text, 1) as YamlSequence).items

        assertEquals(listOf(text.indexOf("- *nope"), text.indexOf("- *a")), items.map { it.itemStart })
        assertEquals(listOf(2, 3), items.map { it.line })
    }

    @Test
    fun `an alias that stays in a copy has the item start of the alias that asked for the copy`() {
        val text = "a: &a [*nope]\ns:\n  - *a\n"
        val copy = ((value(text, 1) as YamlSequence).items.single() as YamlSequence).items.single()

        assertEquals(text.indexOf("- *a"), copy.itemStart)
    }

    @Test
    fun `an alias inside a copy is copied at the alias that is written, not at its own place`() {
        val text = "a: &a [1]\nb: &b [*a]\nc: *b\n"
        val inner = (value(text, 2) as YamlSequence).items.single()

        assertEquals(2, inner.line)
        assertEquals(text.indexOf("*b"), inner.offset)
    }

    @Test
    fun `duplicate keys are all kept`() {
        assertEquals("{a: 1, a: 2}", root("a: 1\na: 2\n"))
    }

    @Test
    fun `an error stops the nodes after it and the documents after it`() {
        val levels = YamlParser.MAX_DEPTH - 5
        val deep = "[".repeat(levels) + "1" + "]".repeat(levels)
        val resolved = resolve("a: &a $deep\nb: [[[[[[[[[[*a]]]]]]]]]]\nc: x\n---\nd: 1\n")

        assertTrue(resolved.error != null)
        assertEquals(1, resolved.documents.size)
        val keys = (resolved.documents.single().root as YamlMapping).entries.map { dump(it.key) }
        assertEquals(listOf("a", "b"), keys)
    }

    @Test
    fun `copies may reach the depth limit but not pass it, of sequences and of mappings`() {
        val n = 100

        fun nested(
            open: String,
            close: String,
            wrappers: Int,
        ) = resolve(
            "a: &a ${open.repeat(n)}1${close.repeat(n)}\nb: ${open.repeat(wrappers)}*a${close.repeat(wrappers)}\n",
        )

        for ((open, close) in listOf("[" to "]", "{k: " to "}")) {
            assertNull(nested(open, close, YamlParser.MAX_DEPTH - 1 - n).error, open)
            assertTrue(nested(open, close, YamlParser.MAX_DEPTH - n).error != null, open)
        }
    }

    @Test
    fun `merges may nest up to the depth limit but not past it`() {
        fun chain(length: Int) =
            resolve(
                (1..length).joinToString("") { i ->
                    if (i == 1) "m1: &m1 {k1: 1}\n" else "m$i: &m$i {<<: *m${i - 1}, k$i: 1}\n"
                },
            )

        assertNull(chain(YamlParser.MAX_DEPTH - 1).error)
        assertTrue(chain(YamlParser.MAX_DEPTH).error != null)
    }

    @Test
    fun `an alias that stays costs a node, so a cut can fall on it`() {
        assertFalse(resolve("a: &a [1, *a]\n", 5).truncated)
        assertTrue(resolve("a: &a [1, *a]\n", 4).truncated)
        assertEquals(4, count(resolve("a: &a [1, *a]\n", 4)))
    }

    @Test
    fun `looking at the aliases of a merge and leaving entries out costs nodes`() {
        val text = "b: &b {x: 1}\nd:\n  <<: [*b, *b, *b]\n"
        val visible = count(resolve(text))

        assertFalse(resolve(text, visible + 5).truncated)
        assertTrue(resolve(text, visible + 4).truncated)
    }

    @Test
    fun `a mapping that merges itself stays a mapping with its alias, also where it is merged`() {
        val text = "m: &m\n  <<: *m\n  k: 1\nd:\n  <<: *m\n"

        assertEquals("{<<: *m!, k: 1}", dump(value(text, 1)))
    }

    @Test
    fun `entries merged through another mapping sit at the alias that is written`() {
        val text = "a: &a {x: 1}\nm: &m {<<: *a}\nd:\n  <<: *m\n"
        val entry = (value(text, 2) as YamlMapping).entries.single()

        assertEquals("m", entry.origin)
        assertEquals(text.indexOf("*m"), entry.key.offset)
        assertEquals(3, entry.key.line)
    }

    @Test
    fun `a recursive mapping in a merge sequence is skipped, the others merge`() {
        val text = "b: &b {y: 1}\na: &a\n  <<: [*a, *b]\n  x: 2\n"

        assertEquals("{y<b: 1, x: 2}", dump(value(text, 1), marks = true))
    }

    @Test
    fun `a merge sequence with an alias of a scalar or of nothing stays as written`() {
        for (other in listOf("*s", "*nope")) {
            val merge = value("s: &s 1\nm: &m {x: 1}\nd:\n  <<: [*m, $other]\n", 2) as YamlMapping

            assertEquals("<<", (merge.entries.single().key as YamlScalar).value, other)
            assertFalse(merge.entries.single().copied, other)
        }
    }

    @Test
    fun `an empty merge sequence stays as written`() {
        assertEquals("{<<: []}", root("<<: []\n"))
    }

    @Test
    fun `a merge key that stays as written is no local key against merged ones`() {
        val text = "a: &a {<<: 5, x: 1}\nd:\n  <<: *a\n"

        assertEquals("{<<: 5, x: 1}", dump(value(text, 1)))
    }
}
