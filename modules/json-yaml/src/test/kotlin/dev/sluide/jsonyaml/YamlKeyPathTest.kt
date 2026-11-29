package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** The YAML key path index; `‸` in a text marks the offset and `\n` stands for a line break. */
class YamlKeyPathTest {
    private fun text(raw: String) = raw.replace("\\n", "\n")

    private fun index(raw: String) = checkNotNull(KeyPaths.yaml(text(raw)))

    private fun show(segments: List<PathSegment>) =
        segments.joinToString("") {
            when (it) {
                is PathSegment.Key -> ".${it.name}"
                is PathSegment.Index -> "[${it.index}]"
            }
        }

    /** `document:path` (`root` when empty), or `null` when no node is at the mark. */
    private fun at(marked: String): String {
        val raw = text(marked)
        val offset = raw.indexOf('‸')
        val found = KeyPaths.yaml(raw.removeRange(offset, offset + 1))!!.at(offset) ?: return "null"
        return "${found.document}:${show(found.segments).ifEmpty { "root" }}"
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(
        delimiter = '¦',
        quoteCharacter = '¶',
        value = [
            "a: ‸1¦0:.a",
            "‸a: 1¦0:.a",
            "a‸: 1¦0:.a",
            "a: 1‸¦0:.a",
            "a: 1\\n‸b: 2¦0:.b",
            "a: 1\\n‸\\nb: 2¦0:root",
            "a:\\n  - x\\n  - ‸y¦0:.a[1]",
            "a:\\n- x\\n- ‸y¦0:.a[1]",
            "a:\\n  - name: ‸a\\n    v: 1¦0:.a[0].name",
            "- ‸a\\n- b¦0:[0]",
            "‸- a\\n- b¦0:[0]",
            "- a\\n‸- b¦0:[1]",
            "- a\\n-‸ b¦0:[1]",
            "-‸\\n- x¦0:[0]",
            "a:\\n  ‸- x\\n  - y¦0:.a[0]",
            "- ‸name: app\\n  image: x¦0:[0].name",
            "- # c\\n  ‸a: 1¦0:[0].a",
            "‸- # c\\n  a: 1¦0:[0]",
            "- # c -\\n  ‸a: 1¦0:[0].a",
            "[a, #-\\n ‸b]¦0:[1]",
            "a: &x\\n  - y\\n  ‸- z¦0:.a[1]",
            "a: !!seq\\n  - y\\n  ‸- z¦0:.a[1]",
            "- - a\\n  ‸- b¦0:[0][1]",
            "- x:\\n    - y\\n  # - z\\n  ‸w: 1¦0:[0].w",
            "[a, ‸-b]¦0:[1]",
            "- - ‸a¦0:[0][0]",
            "[a, ‸b]¦0:[1]",
            "[a: 1 ‸, b]¦0:root",
            "{a: 1 ‸}¦0:root",
            "{a: 1}‸¦0:root",
            "x:\\n  - a\\n‸\\ny: 1¦0:root",
            "[a: 1,‸ b]¦0:root",
            "[a: ‸1, b]¦0:[0].a",
            "- &x {a: 1}‸\\n- b¦0:[0]",
            "{a: 1, b: [x, ‸y]}¦0:.b[1]",
            "{a: ‸1, b: 2}¦0:.a",
            "{a: 1,‸ b: 2}¦0:root",
            "a: |\\n  line1\\n  li‸ne2\\nb: 1¦0:.a",
            "a: |\\n  line\\n\\n\\n‸\\nb: 1¦0:root",
            "a: >\\n  x\\n  ‸y\\nb: 1¦0:.a",
            "a: >\\n  line\\n\\n\\n‸\\nb: 1¦0:root",
            "a‸:\\nb: 1¦0:.a",
            "-‸\\n- x¦0:[0]",
            "a: one\\n  tw‸o\\nb: 1¦0:.a",
            "a: \"one\\n  tw‸o\"\\nb: 1¦0:.a",
            "a: 1\\n# c‸\\nb: 2¦0:root",
            "a: 1 # c‸\\nb: 2¦0:root",
            "a: &x ‸1\\nb: *x¦0:.a",
            "a: &x 1\\nb: *‸x¦0:.b",
            "a: &x 1\\n*‸x : 2¦0:.*x",
            "- &x ‸a¦0:[0]",
            "ab‸c¦0:root",
            "a: &x 1\\n? [*x]\\n: ‸v\\nz: 1¦0:.?",
            "a: &x 1\\n*x : ‸2¦0:.*x",
            "a: &x\\n  b: ‸1¦0:.a.b",
            "? [a, b]\\n: ‸v¦0:.?",
            "? [a, ‸b]\\n: v¦0:.?",
            "? {a: 1}\\n: v\\nz: ‸1¦0:.z",
            "1: ‸x¦0:.1",
            "a:\\n  1: ‸x¦0:.a.1",
            "\"a b\": ‸1¦0:.a b",
            "'it''s': ‸1¦0:.it's",
            "\"a\\u0041\": ‸1¦0:.aA",
            "a: \"😀\"\\nb: ‸1¦0:.b",
            "😀: ‸1¦0:.😀",
            "\uFEFFa: ‸1¦0:.a",
            "a: 1\\n---\\nb: ‸2¦1:.b",
            "a: 1\\n...\\n---\\nb: ‸2¦1:.b",
            "a: 1\\n---\\nb: 2\\n---\\n- ‸x¦2:[0]",
            "a: 1\\n‸---\\nb: 2¦null",
            "‸¦null",
            "{a: [1, ‸2¦0:.a[1]",
            "{a: [1, 2 ‸¦0:.a",
            "a:\\n  b: ‸1\\n c: 2¦0:.a.b",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `finds the innermost node`(
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, at(marked))
    }

    @ParameterizedTest(name = "{0} has {1} documents")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '¶',
        value = [
            "¶¶|0",
            "# only a comment|0",
            "a: 1|1",
            "---\\n---|2",
            "a: 1\\n---\\nb: 2\\n...\\n---\\nc: 3|3",
            "%YAML 1.2\\n---\\na: 1|1",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `counts the documents`(
        raw: String,
        count: Int,
    ) {
        assertEquals(count, index(raw).documents)
    }

    @Test
    fun `indexes the text before an escape cut off at the end`() {
        val text = "a: 1\nb: \"\\x"
        val index = checkNotNull(KeyPaths.yaml(text))
        assertEquals(".a", KeyPathNotation.jq(index.at(0)!!.segments))
        assertEquals(emptyList<PathSegment>(), index.at(text.length)?.segments)
    }

    @Test
    fun `marks a collection key and an alias key as not a string`() {
        val complex = index("? [a, b]\n: v").at(10)!!
        assertEquals(listOf<PathSegment>(PathSegment.Key("?", false)), complex.segments)
        val alias = index("a: &x 1\n*x : 2").at(9)!!
        assertEquals(listOf<PathSegment>(PathSegment.Key("*x", false)), alias.segments)
        assertNull(KeyPathNotation.jq(alias.segments))
        assertNull(KeyPathNotation.dotted(complex.segments))
    }

    @Test
    fun `keeps a scalar key as a string with its decoded value`() {
        assertEquals(listOf<PathSegment>(PathSegment.Key("1")), index("1: x").at(3)!!.segments)
        assertEquals(listOf<PathSegment>(PathSegment.Key("a b")), index("\"a b\": x").at(7)!!.segments)
        assertEquals(listOf<PathSegment>(PathSegment.Key("a\tb")), index("\"a\\tb\": x").at(8)!!.segments)
    }

    @Test
    fun `jumps to the key of a member and to the anchor of an item`() {
        val members = index("a:\n  b: 1").at(8)!!
        assertEquals(listOf(0, 5), members.jumpOffsets)
        assertEquals(0, members.rootOffset)
        // a complex key's member starts at the key's collection, not inside it
        assertEquals(listOf(2), index("? [[a], b]\n: v").at(13)!!.jumpOffsets)
        // an item of a block sequence starts at its dash, also when an anchor is in front of the text
        val item = index("- &x a\n- b").at(5)!!
        assertEquals(listOf(0), item.jumpOffsets)
        assertEquals(0, item.rootOffset)
        assertEquals(listOf(0, 2), index("- - a").at(4)!!.jumpOffsets)
        // a comment between the dash and the value does not move it, not even one that ends in a dash
        assertEquals(listOf(0, 8), index("- # c\n  a: 1").at(8)!!.jumpOffsets)
        assertEquals(listOf(0, 10), index("- # c -\n  a: 1").at(10)!!.jumpOffsets)
        assertEquals(listOf(0, 9), index("- # c\r\n  a: 1").at(9)!!.jumpOffsets)
        assertEquals(listOf(0, 8), index("- # c\r  a: 1").at(8)!!.jumpOffsets)
        assertEquals(listOf(0, 5, 11), index("a:\r  -\r    b: 1").at(11)!!.jumpOffsets)
        // a comment line with a dash at the column is not the item's dash
        assertEquals(listOf(0, 5, 17), index("a:\n  -\n# - d\n    b: 1").at(17)!!.jumpOffsets)
        // a dash behind something else than spaces and dashes (here `: `) is not found: the value start
        assertEquals(listOf(2, 8), index("? a\n: - x\n  - y").at(8)!!.jumpOffsets)
        assertEquals(listOf(2, 12), index("? a\n: - x\n  - y").at(14)!!.jumpOffsets)
        assertEquals(listOf(3, 9), index("\n? a\n: - x").at(9)!!.jumpOffsets)
        // a flow sequence's item starts at its value, whatever a comment in front ends in
        assertEquals(listOf(4), index("[a, b]").at(4)!!.jumpOffsets)
        assertEquals(listOf(8), index("[a, #-\n b]").at(8)!!.jumpOffsets)
    }

    @Test
    fun `finds an item of a block sequence at its dash`() {
        val raw = "a:\n  - x\n  - y"
        val index = index("- name: app\n  image: x\n- - a")
        assertEquals(KeyPathFind.Found(0), index.find(".[0]", 0))
        assertEquals(KeyPathFind.Found(23), index.find("/1", 0))
        assertEquals(KeyPathFind.Found(23), index.find(".[1]", 0))
        assertEquals(KeyPathFind.Found(25), index.find(".[1][0]", 0))
        assertEquals(KeyPathFind.Found(11), index(raw).find(".a[1]", 0))
    }

    @Test
    fun `gives the offsets in UTF-16 units behind non-BMP characters`() {
        val index = index("😀: 1\n😀😀: 2")
        assertEquals(KeyPathFind.Found(6), index.find("😀😀", 0))
        assertEquals(listOf(6), index.at(11)!!.jumpOffsets)
    }

    @Test
    fun `gives the offsets of a text behind a BOM`() {
        assertEquals(KeyPathFind.Found(1), index("\uFEFFa: 1").find("a", 0))
    }

    @Test
    fun `searches the document of the caret`() {
        val raw = "a: 1\n---\nb: 2\n---\na: 3"
        val index = index(raw)
        assertEquals(KeyPathFind.Found(raw.lastIndexOf("a")), index.find(".a", raw.length))
        assertEquals(KeyPathFind.Found(0), index.find(".a", 0))
        assertEquals(KeyPathFind.NotFound("Not found: .a"), index.find(".a", raw.indexOf("b")))
        assertEquals(KeyPathFind.Found(raw.indexOf("b")), index.find(".b", raw.indexOf("b")))
    }

    @Test
    fun `finds nothing in an empty document`() {
        assertEquals(
            KeyPathFind.NotFound("Not found: the document at the caret has no value"),
            index("---\n---\na: 1").find(".a", 0),
        )
    }

    @Test
    fun `ends the open collections at the error and indexes what came before`() {
        val raw = "a:\n  b: 1\n  c: [x, y\nd: 2"
        val index = index(raw)
        assertEquals(KeyPathFind.Found(5), index.find(".a.b", 0))
        assertEquals(".a.c[0]", show(index.at(16)!!.segments))
        // SnakeYAML's error is at the colon after `y\nd`, offset 22
        assertEquals(".a.c[1]", show(index.at(22)!!.segments))
        assertNull(index.at(raw.length))
    }

    @Test
    fun `ends the root at the error before the text end`() {
        val raw = "a: b: c\nd: 1"
        assertNull(index(raw).at(raw.indexOf("d")))
    }

    @Test
    fun `stops at the depth limit`() {
        val index = index("[".repeat(201))
        assertEquals(199, index.at(199)!!.segments.size)
        assertEquals(199, index.at(200)!!.segments.size)
        assertNull(index.at(201))
    }

    @Test
    fun `ignores the events behind the depth limit`() {
        val index = index("[".repeat(201) + "x" + "]".repeat(201))
        assertEquals(199, index.at(200)!!.segments.size)
        assertNull(index.at(201))
        assertNull(index.at(202))
    }

    @Test
    fun `counts the nesting of a complex key towards the depth limit`() {
        val raw = "? " + "[".repeat(200) + "]".repeat(200) + "\n: v"
        assertNull(index(raw).at(raw.length - 1))
    }

    @Test
    fun `indexes the deepest allowed nesting`() {
        val raw = "[".repeat(200) + "]".repeat(200)
        assertEquals(199, index(raw).at(199)!!.segments.size)
    }

    @Test
    fun `asks to cancel every 1024 events and returns null`() {
        val raw = "- a\n".repeat(1500)
        var asks = 0
        assertNull(KeyPaths.yaml(raw) { asks++ >= 0 })
        assertEquals(1, asks)
        asks = 0
        assertNotNull(KeyPaths.yaml(raw) { asks++ < 0 })
        assertEquals(1, asks)
    }

    @Test
    fun `does not ask a short text`() {
        assertNotNull(KeyPaths.yaml("a: 1") { error("asked") })
    }

    @Test
    fun `finds every path of a document by its notations`() {
        val raw =
            """
            spec:
              containers:
                - name: web
                  image: "x:1"
                  ports: [80, 443]
                - {name: db, 'a.b': 1}
              x/y: ~
              é: [[1, 2], [3]]
            """.trimIndent()
        val index = index(raw)
        val notations =
            listOf(KeyPathNotation::jq, KeyPathNotation::jsonPath, KeyPathNotation::pointer, KeyPathNotation::dotted)
        var checked = 0
        for (offset in 0..raw.length) {
            val found = index.at(offset) ?: continue
            for (notation in notations) {
                val query = notation(found.segments) ?: continue
                val target = index.find(query, offset) as? KeyPathFind.Found
                assertNotNull(target, "$query at $offset")
                assertEquals(found.segments, index.at(target!!.offset)!!.segments.take(found.segments.size), query)
                assertTrue(target.offset <= offset, query)
                checked++
            }
        }
        assertTrue(checked > 100)
    }
}
