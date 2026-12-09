package dev.sluide.editors.asciidoc.engine

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AsciidocLinesTest {
    @TempDir
    lateinit var root: Path

    private val text =
        """
        = Lines Document Title
        Jane Doe <jane@example.org>
        :toc:

        Preamble paragraph.

        == First Section

        A paragraph
        over two lines.

        * ulist item one
        * ulist item two
        ** nested item

        . olist one
        . olist two

        [cols="1,1"]
        |===
        |cell a1 |cell b1
        |===

        ----
        listing block
        ----

        ....
        literal block
        ....

        NOTE: An admonition paragraph.

        [TIP]
        ====
        Admonition block.
        ====

        .Example title
        ====
        Inside example.
        ====

        ****
        Inside sidebar.
        ****

        [quote, Someone]
        ____
        A quote.
        ____

        image::picture.png[Alt text]

        == Included

        include::inc/chapter.adoc[]

        After include paragraph.

        include::second.adoc[]
        """.trimIndent()

    private fun convert(): AsciidocResult {
        root.resolve("inc").createDirectories()
        root
            .resolve(
                "inc/chapter.adoc",
            ).writeText("=== Included Section\n\nIncluded paragraph.\n\ninclude::nested.adoc[]\n")
        root.resolve("inc/nested.adoc").writeText("Nested paragraph.\n\n----\nnested listing\n----\n")
        // The first block of an include carries the include line already; the second needs the include's id.
        root.resolve("second.adoc").writeText("Second first paragraph.\n\nSecond paragraph.\n")
        return engine.convert(text, root.resolve("main.adoc"), root)
    }

    @Test
    fun `blocks carry their 0-based source line`() {
        val result = convert()

        val lines =
            mapOf(
                "h1" to 0,
                "div.paragraph:has(p:containsOwn(Preamble paragraph))" to 4,
                "div.sect1:has(> h2:containsOwn(First Section))" to 6,
                "div.paragraph:has(p:containsOwn(A paragraph))" to 8,
                "div.ulist:has(> ul > li > p:containsOwn(ulist item one))" to 11,
                "li:has(> p:containsOwn(ulist item one))" to 11,
                "li:has(> p:containsOwn(ulist item two))" to 12,
                "div.ulist:has(> ul > li > p:containsOwn(nested item))" to 13,
                "li:has(> p:containsOwn(nested item))" to 13,
                "div.olist" to 15,
                "li:has(> p:containsOwn(olist two))" to 16,
                "table.tableblock" to 19,
                "div.listingblock:has(pre:containsOwn(listing block))" to 23,
                "div.literalblock" to 27,
                "div.admonitionblock.note" to 31,
                "div.admonitionblock.tip" to 34,
                "div.paragraph:has(p:containsOwn(Admonition block))" to 35,
                "div.exampleblock" to 39,
                "div.sidebarblock" to 43,
                "div.quoteblock" to 48,
                "div.imageblock" to 52,
                "div.sect1:has(> h2:containsOwn(Included))" to 54,
            )
        assertEquals(lines, lines.mapValues { (query, _) -> lineOf(result, query) })
    }

    @Test
    fun `blocks from includes and a nested include carry their outer include line`() {
        val result = convert()

        val lines =
            listOf(
                "div.sect2:has(> h3:containsOwn(Included Section))",
                "div.paragraph:has(p:containsOwn(Included paragraph))",
                "div.paragraph:has(p:containsOwn(Nested paragraph))",
                "div.listingblock:has(pre:containsOwn(nested listing))",
            )
        assertEquals(lines.map { 56 }, lines.map { lineOf(result, it) })
        assertEquals(58, lineOf(result, "div.paragraph:has(p:containsOwn(After include paragraph))"))
        assertEquals(60, lineOf(result, "div.paragraph:has(p:containsOwn(Second paragraph.))"))
    }

    @Test
    fun `lines never decrease in page order and no line role is left`() {
        val result = convert()

        val lines = page(result).select("[data-line]").map { it.attr("data-line").toInt() }
        assertEquals(lines.sorted(), lines)
        assertTrue(lines.size > 25, "lines: $lines")
        assertTrue(page(result).select("[class~=sluide-line-]").isEmpty(), result.body)
    }

    @Test
    fun `an author's roles that look like line roles stay roles`() {
        val result = engine.convert("[.sl-7]\nSee [.sl-1]#this#.\n", root.resolve("main.adoc"), root)

        val span = page(result).selectFirst("span:containsOwn(this)")
        assertEquals("sl-1", span?.className(), result.body)
        assertFalse(span!!.hasAttr("data-line"), result.body)
        val paragraph = page(result).selectFirst("div.paragraph")
        assertEquals("paragraph sl-7", paragraph?.className(), result.body)
        assertEquals("1", paragraph!!.attr("data-line"), result.body)
    }

    @Test
    fun `blocks in AsciiDoc table cells and in descriptions carry their lines`() {
        val text = "|===\na|\n* cell item\n\nCell paragraph.\n|===\n\nterm:: Desc\n+\n----\nattached\n----\nalone::\n"

        val result = engine.convert(text, root.resolve("main.adoc"), root)

        val lines =
            mapOf(
                "div.ulist:has(p:containsOwn(cell item))" to 2,
                "div.paragraph:has(p:containsOwn(Cell paragraph))" to 4,
                "div.listingblock" to 9,
            )
        assertEquals(lines, lines.mapValues { (query, _) -> lineOf(result, query) })
    }

    @Test
    fun `table column widths move from the style to the width attribute`() {
        val result = engine.convert("[cols=\"1,3\"]\n|===\n|a |b\n|===\n", root.resolve("main.adoc"), root)

        assertEquals(listOf("25%", "75%"), page(result).select("col").map { it.attr("width") })
        assertTrue(page(result).select("col[style]").isEmpty(), result.body)
    }

    @Test
    fun `the title line counts lines above the title`() {
        val result = engine.convert("// a comment\n:author: Jane\n= Title\n\ntext\n", root.resolve("main.adoc"), root)

        assertEquals(2, lineOf(result, "h1"))
        assertEquals("Title", result.title)
    }

    companion object {
        private lateinit var engine: AsciidocEngine

        @BeforeAll
        @JvmStatic
        fun start() {
            engine = startedEngine()
        }

        @AfterAll
        @JvmStatic
        fun close() = engine.close()
    }
}
