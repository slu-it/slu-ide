package dev.sluide.editors.markdown.checks

import dev.sluide.editors.markdown.MarkdownRenderer
import dev.sluide.editors.markdown.Step
import dev.sluide.editors.markdown.walk
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.Node
import org.commonmark.node.Text
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** How the destination of a link is found in the text ([inlineDestination], [definitionDestination]) and sorted. */
class LinkDestinationsTest {
    private fun nodes(text: String): List<Node> {
        val found = mutableListOf<Node>()
        MarkdownRenderer.parse(text, frontMatter = true, inlines = true).walk {
            if (it is Link || it is Image || it is LinkReferenceDefinition) found += it
            Step.INTO
        }
        return found
    }

    /** What is written as the destination of every link, image and definition of [text], in tree order. */
    private fun written(text: String): List<String?> =
        nodes(text).map { node ->
            val raw =
                when (node) {
                    is Link -> inlineDestination(text, node, image = false)
                    is Image -> inlineDestination(text, node, image = true)
                    else -> definitionDestination(text, node)
                }
            raw?.let { text.substring(it.start, it.end) }
        }

    @Test
    fun `an inline destination follows the label bracket up to white space or the closing parenthesis`() {
        assertEquals(listOf("a.md"), written("[x](a.md)"))
        assertEquals(listOf("a.md"), written("[x]( a.md )"))
        assertEquals(listOf("a.md"), written("[x](a.md \"title\")"))
        assertEquals(listOf("a.md"), written("[x ](a.md)"), "white space before the bracket")
        assertEquals(listOf("a.md"), written("tail [x](a.md)"), "at the end of the text")
        assertEquals(listOf("a(b(c)).md"), written("[x](a(b(c)).md)"))
        assertEquals(listOf("a\\)b.md"), written("[x](a\\)b.md)"))
        assertEquals(listOf("a b.md"), written("[x](<a b.md>)"))
        assertEquals(listOf("a\\>b"), written("[x](<a\\>b>)"))
        assertEquals(listOf(""), written("[x](<>)"))
    }

    @Test
    fun `images and links with no label children, multi-line labels and nested markup are found`() {
        assertEquals(listOf("i.png"), written("![](i.png)"))
        assertEquals(listOf("l.md"), written("[](l.md)"))
        assertEquals(listOf("l.md"), written("[one\ntwo](l.md)"))
        assertEquals(listOf("o.md", "i.png"), written("[**b** ![alt](i.png)](o.md)"))
        assertEquals(listOf("b.md"), written("> [a](\n> b.md)"), "the quote's marker is not the destination")
        assertEquals(listOf("a.md"), written("[a\\]](a.md)"))
    }

    @Test
    fun `a reference link, a reference image and an autolink have no inline destination`() {
        assertEquals(listOf(null, null, "r.md"), written("[x][ref] ![y][ref]\n\n[ref]: r.md"))
        assertEquals(listOf(null), written("<https://example.com/x>"))
    }

    @Test
    fun `a node without source spans, or with a last child without, has no destination`() {
        val text = "[x](a.md)"
        assertNull(inlineDestination(text, Link("a.md", null), image = false))
        assertNull(inlineDestination(text, Image("a.md", null), image = true))
        assertNull(definitionDestination(text, LinkReferenceDefinition("x", "a.md", null)))
        val (link) = nodes(text)
        val spanless = Link("a.md", null).apply { addSourceSpan(link.sourceSpans.single()) }
        spanless.appendChild(Text("x"))
        assertNull(inlineDestination(text, spanless, image = false), "the end of the label is unknown")
    }

    @Test
    fun `a label that ends in a line break still ends at its bracket`() {
        assertEquals(listOf("a.md"), written("[a\n](a.md)"))
    }

    @Test
    fun `a definition's destination follows its label, wherever it stands`() {
        assertEquals(listOf("a.md"), written("[a]: a.md"))
        assertEquals(listOf("a.md"), written("text\n\n[a]: a.md \"t\""))
        assertEquals(listOf("a b.md"), written("[a]: <a b.md>"))
        assertEquals(listOf("a.md"), written("[a\\]b]: a.md"))
        assertEquals(listOf("a.md"), written("> [a]:\n> a.md"))
        assertEquals(listOf("a.md"), written("- [a]: a.md"))
    }

    private fun local(
        written: String,
        path: String?,
        fragment: String? = null,
        absolute: Boolean = false,
    ) = LinkTo.Local(written, path, absolute, fragment)

    @Test
    fun `files are told from their query and fragment, and escapes are decoded`() {
        assertEquals(local("a.md", "a.md"), classify("a.md"))
        assertEquals(local("./a.md", "./a.md"), classify("./a.md"))
        assertEquals(local("/a.md", "/a.md"), classify("/a.md"))
        assertEquals(local("a.md", "a.md"), classify("a.md?x=1"))
        assertEquals(local("a.md", "a.md", "top"), classify("a.md#top"))
        assertEquals(local("a.md", "a.md", ""), classify("a.md#"))
        assertEquals(local("a.md", "a.md", "y"), classify("a.md?x#y"))
        assertEquals(local("a.md", "a.md", "x?y"), classify("a.md#x?y"))
        assertEquals(local("a%20b.md", "a b.md"), classify("a%20b.md"))
        assertEquals(local("a b.md", "a b.md"), classify("a b.md"))
        assertEquals(local("a%23b.md", "a#b.md"), classify("a%23b.md"))
        assertEquals(local("100%.md", null), classify("100%.md"), "does not decode: no file to look up")
        assertEquals(local("file:///t/a%20b.md", "/t/a b.md", absolute = true), classify("file:///t/a%20b.md"))
        assertEquals(local("a.md", "a.md"), classify("  a.md  "))
    }

    @Test
    fun `a file URI keeps its scheme as written and is absolute where its path is`() {
        assertEquals(local("file:///tmp/a.md", "/tmp/a.md", absolute = true), classify("file:///tmp/a.md"))
        assertEquals(local("FILE:/tmp/a.md", "/tmp/a.md", absolute = true), classify("FILE:/tmp/a.md"))
        assertEquals(
            local("file://host/tmp/a.md", "/tmp/a.md", "x", absolute = true),
            classify("file://host/tmp/a.md#x"),
        )
        assertEquals(local("file:a.md", "a.md"), classify("file:a.md"))
        assertEquals(local("file:a.md", "a.md", "f"), classify("file:a.md?q#f"))
    }

    @Test
    fun `an anchor is what follows the first hash, a hash alone is the top`() {
        assertEquals(LinkTo.Anchor(""), classify("#"))
        assertEquals(LinkTo.Anchor("intro"), classify("#intro"))
        assertEquals(LinkTo.Anchor("a#b"), classify("#a#b"))
    }

    @Test
    fun `empty destinations, other schemes, scheme-relative ones and no path are not checked`() {
        listOf(
            "",
            "   ",
            "//cdn.example.com/x.js",
            "http://x",
            "HTTPS://x",
            "mailto:me@example.com",
            "C:\\x",
            "tel:1",
            "a+b.c-d:x",
            "file:",
            "file://host",
            "file:?q",
            "?query",
        ).forEach { assertEquals(LinkTo.Unchecked, classify(it), "[$it]") }
    }
}
