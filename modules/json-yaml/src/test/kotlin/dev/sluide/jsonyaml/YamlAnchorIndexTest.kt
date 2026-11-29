package dev.sluide.jsonyaml

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The anchor index: spans, bindings, documents, prefix on a syntax error, lookups. */
class YamlAnchorIndexTest {
    private fun index(text: String) = checkNotNull(YamlAnchors.index(text) { false })

    /** `name|node text|document` per anchor. */
    private fun YamlAnchorIndex.anchorsOf(text: String) =
        anchors.map { "${it.name}|${text.substring(it.nodeStart, it.nodeEnd)}|${it.document}" }

    /** `name->anchor index (or -)@document` per alias. */
    private fun YamlAnchorIndex.aliasesOf() = aliases.map { "${it.name}->${it.anchor ?: "-"}@${it.document}" }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tables")
    fun `anchors with their node text and aliases with their bindings`(
        text: String,
        anchors: List<String>,
        aliases: List<String>,
    ) {
        val index = index(text)
        assertEquals(anchors, index.anchorsOf(text))
        assertEquals(aliases, index.aliasesOf())
        assertTrue(index.complete)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("offsetTexts")
    fun `name spans are exact with a BOM, CRLF and surrogate pairs before`(text: String) {
        val index = index(text)
        assertEquals(1, index.anchors.size)
        assertEquals(1, index.aliases.size)
        val anchor = index.anchors.single()
        val alias = index.aliases.single()
        assertEquals("x", text.substring(anchor.nameStart, anchor.nameEnd))
        assertEquals('&', text[anchor.nameStart - 1])
        assertEquals("x", text.substring(alias.nameStart, alias.nameEnd))
        assertEquals('*', text[alias.nameStart - 1])
        assertEquals(anchor.nameStart - 1, anchor.nodeStart)
        assertEquals(0, alias.anchor)
    }

    @Test
    fun `an error in the middle keeps what the parse reached and is not complete`() {
        val text = "a: &x 1\nb: *x\nc: [1\n"
        val index = index(text)
        assertEquals(false, index.complete)
        assertEquals(listOf("x"), index.anchors.map { it.name })
        assertEquals(listOf("x->0@0"), index.aliasesOf())
    }

    @Test
    fun `an anchored collection cut off by an error ends where the last node read ended`() {
        val text = "a: &x\n  b: 1\n  c: [1\n"
        val anchor = index(text).anchors.single()
        assertEquals("&x\n  b: 1\n  c: [1", text.substring(anchor.nodeStart, anchor.nodeEnd))
    }

    @Test
    fun `an error leaves the node of a finished anchor as it was`() {
        val text = "a: &x 1\nb: [1\n"
        val anchor = index(text).anchors.single()
        assertEquals("&x 1", text.substring(anchor.nodeStart, anchor.nodeEnd))
    }

    @Test
    fun `an error closes the open anchored collection and no other anchor`() {
        val text = "a: &p 1\nb: &q\n  c: [1\n"
        val nodes = index(text).anchors.map { text.substring(it.nodeStart, it.nodeEnd) }
        assertEquals(listOf("&p 1", "&q\n  c: [1"), nodes)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("keysWithoutValue")
    fun `a key without a value does not extend the anchored node`(
        text: String,
        node: String,
    ) {
        val anchor = index(text).anchors.single()
        assertEquals(node, text.substring(anchor.nodeStart, anchor.nodeEnd))
    }

    @Test
    fun `an anchored collection cut off before any content ends with its name`() {
        val text = "a: 1\nb: &x [\n"
        val anchor = index(text).anchors.single()
        assertEquals("&x", text.substring(anchor.nodeStart, anchor.nodeEnd))
    }

    @Test
    fun `an anchored block collection ends after its last entry, also an empty one`() {
        val text = "a: &x\n  b:\n  c:\nd: *x\n"
        val anchor = index(text).anchors.single()
        assertEquals("&x\n  b:\n  c:", text.substring(anchor.nodeStart, anchor.nodeEnd))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["a: &x 1\nb: \"\\UFFFFFFFF\"\n", "a: &x 1\nb: \"\\x"])
    fun `a bad escape ends the index like a syntax error`(text: String) {
        val index = index(text)
        assertEquals(false, index.complete)
        assertEquals(listOf("x"), index.anchors.map { it.name })
    }

    @Test
    fun `cancelled is asked every 1024 events`() {
        val text = "- &a 1\n".repeat(3000)
        var asked = 0
        // 3000 items and the 6 events around them: the polls come at the 1024th and the 2048th
        assertNotNull(
            YamlAnchors.index(text) {
                asked++
                false
            },
        )
        assertEquals(2, asked)
    }

    @Test
    fun `usagesOf of a position outside the anchors and anchorAt and aliasAt of a text without any are empty`() {
        val index = index("a: &x 1\nb: *x\nc: *y\n")
        assertEquals(emptyList(), index.usagesOf(1))
        assertEquals(emptyList(), index.usagesOf(-1))
        assertEquals(listOf(null), index.aliases.filter { it.name == "y" }.map { it.anchor })
        val none = index("a: 1\n")
        assertNull(none.anchorAt(0))
        assertNull(none.aliasAt(0))
    }

    @Test
    fun `lookups agree with the spans at every offset of a text with many anchors`() {
        val text = (0 until 40).joinToString("") { "k$it: &a$it v\nj$it: *a$it\n" }
        val index = index(text)
        for (offset in 0..text.length) {
            val anchor = index.anchors.indexOfFirst { offset in (it.nameStart - 1)..it.nameEnd }.takeIf { it >= 0 }
            val alias = index.aliases.indexOfFirst { offset in (it.nameStart - 1)..it.nameEnd }.takeIf { it >= 0 }
            assertEquals(anchor, index.anchorAt(offset), "anchor at $offset")
            assertEquals(alias, index.aliasAt(offset), "alias at $offset")
        }
    }

    @Test
    fun `a cancelled index is null`() {
        val text = "- &a 1\n".repeat(3000)
        assertNull(YamlAnchors.index(text) { true })
    }

    @Test
    fun `anchorAt and aliasAt cover the sign, the name and the place right after it`() {
        val text = "a: &xy 1\nb: *xy\n"
        val index = index(text)
        val amp = text.indexOf('&')
        val star = text.indexOf('*')
        assertEquals(
            listOf(null, 0, 0, 0, 0, null),
            listOf(amp - 1, amp, amp + 1, amp + 2, amp + 3, amp + 4).map { index.anchorAt(it) },
        )
        assertEquals(
            listOf(null, 0, 0, 0, 0, null),
            listOf(star - 1, star, star + 1, star + 2, star + 3, star + 4).map { index.aliasAt(it) },
        )
        assertNull(index.anchorAt(star + 1))
        assertNull(index.aliasAt(amp + 1))
    }

    @Test
    fun `lookups pick the right one among many`() {
        val text = "a: &p 1\nb: &q 2\nc: [*p, *q, *p]\n"
        val index = index(text)
        assertEquals(1, index.anchorAt(text.indexOf("&q") + 1))
        assertEquals(2, index.aliasAt(text.lastIndexOf("*p") + 1))
        assertEquals(1, index.aliasAt(text.indexOf("*q") + 2))
    }

    @Test
    fun `usagesOf gives the aliases bound to the anchor in text order`() {
        val text = "a: &x 1\nb: *x\nc: &x 2\nd: [*x, *x]\ne: *x\n"
        val index = index(text)
        assertEquals(listOf(text.indexOf("*x") + 1), index.usagesOf(0).map { it.nameStart })
        assertEquals(
            listOf(text.indexOf("[*x") + 2, text.indexOf(", *x") + 3, text.indexOf("e: *x") + 4),
            index.usagesOf(1).map { it.nameStart },
        )
    }

    @Test
    fun `an anchor with no alias has no usages`() {
        val index = index("a: &x 1\nb: &y 2\nc: *y\n")
        assertEquals(1, index.usagesOf(1).size)
        assertEquals(emptyList(), index.usagesOf(0))
    }

    @Test
    fun `nesting at the limit is indexed and one level deeper stops the index`() {
        val limit = YamlChecks.MAX_DEPTH
        val ok = "[".repeat(limit - 1) + "&a [1]" + "]".repeat(limit - 1)
        assertTrue(index(ok).complete)
        assertEquals(1, index(ok).anchors.size)
        val deep = "[".repeat(limit) + "&a [1]" + "]".repeat(limit)
        val index = index(deep)
        assertEquals(false, index.complete)
        assertEquals(0, index.anchors.size)
    }

    companion object {
        @JvmStatic
        fun tables(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a: &x 1\nb: *x\n", listOf("x|&x 1|0"), listOf("x->0@0")),
                Arguments.of("a: &m {k: 1}\nb: *m\n", listOf("m|&m {k: 1}|0"), listOf("m->0@0")),
                Arguments.of(
                    "a: &s\n  b: 1\n  c: 2\nd: *s\n",
                    listOf("s|&s\n  b: 1\n  c: 2|0"),
                    listOf("s->0@0"),
                ),
                Arguments.of("[&a 1, *a]\n", listOf("a|&a 1|0"), listOf("a->0@0")),
                Arguments.of("{&a k: 1, b: *a}\n", listOf("a|&a k|0"), listOf("a->0@0")),
                Arguments.of("&a k: 1\n*a : x\n", listOf("a|&a k|0"), listOf("a->0@0")),
                Arguments.of(
                    "base: &b {x: 1}\nd:\n  <<: *b\n",
                    listOf("b|&b {x: 1}|0"),
                    listOf("b->0@0"),
                ),
                Arguments.of(
                    "a: &a {x: 1}\nb: &b {y: 1}\nd:\n  <<: [*a, *b]\n",
                    listOf("a|&a {x: 1}|0", "b|&b {y: 1}|0"),
                    listOf("a->0@0", "b->1@0"),
                ),
                Arguments.of(
                    "a: &x 1\nb: *x\nc: &x 2\nd: *x\n",
                    listOf("x|&x 1|0", "x|&x 2|0"),
                    listOf("x->0@0", "x->1@0"),
                ),
                Arguments.of(
                    "a: &x 1\n---\nb: *x\n---\nc: &x 2\nd: *x\n",
                    listOf("x|&x 1|0", "x|&x 2|2"),
                    listOf("x->-@1", "x->1@2"),
                ),
                Arguments.of(
                    "a: &a !!str x\nb: !!str &b y\n",
                    listOf("a|&a !!str x|0", "b|!!str &b y|0"),
                    emptyList<String>(),
                ),
                Arguments.of(
                    "a: &t |\n  text\n  more\nb: *t\n",
                    listOf("t|&t |\n  text\n  more|0"),
                    listOf("t->0@0"),
                ),
                Arguments.of(
                    "a: &t >\n  text\n  more\nb: *t\n",
                    listOf("t|&t >\n  text\n  more|0"),
                    listOf("t->0@0"),
                ),
                Arguments.of("a: *x\nb: &x 1\n", listOf("x|&x 1|0"), listOf("x->-@0")),
                Arguments.of("a: &x 1\n...\n---\nb: *x\n", listOf("x|&x 1|0"), listOf("x->-@1")),
            )

        @JvmStatic
        fun keysWithoutValue(): Stream<Arguments> =
            Stream.of(
                Arguments.of("x: &m\n  ? a\n# c\ny: *m\n", "&m\n  ? a"),
                Arguments.of("x: &m\n  - ? a\ny: *m\n", "&m\n  - ? a"),
                Arguments.of("x: &m\n  ? a\n  ? b\ny: *m\n", "&m\n  ? a\n  ? b"),
            )

        @JvmStatic
        fun offsetTexts(): Stream<String> =
            Stream.of(
                "﻿a: &x 1\nb: *x\n",
                "a: &x 1\r\nb: *x\r\n",
                "😀: 😀\n😀😀: &x 1\nb: *x\n",
                "﻿😀: &x 1\r\n😀: *x\r\n",
                "a: 1\rb: &x 1\rc: *x\r",
            )
    }
}
