package dev.sluide.editors.asciidoc.checks

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the checks read from the rendered page, and the value Asciidoctor renders for a written macro. */
class RenderedReferencesTest {
    @Test
    fun `references are on the line of their block, a table cell on the nearest line above, up to the next block`() {
        val body =
            """<div data-line="2"><p data-line="2"><a href="a.html">a</a> <img src="p.png"></p></div>
               <table data-line="5"><tr><td><a href="t.html">t</a></td></tr></table>
               <p data-line="9"><a>no href</a></p>"""

        val found = renderedReferences(body).map { listOf(it.value, it.image, it.line, it.end) }

        assertEquals(
            listOf(
                listOf("a.html", false, 2, 5),
                listOf("p.png", true, 2, 5),
                listOf("t.html", false, 5, 9),
            ),
            found,
        )
    }

    @Test
    fun `the last block reaches the end of the text`() {
        assertEquals(Int.MAX_VALUE, renderedReferences("""<p data-line="1"><a href="x">x</a></p>""").single().end)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "link:|x.html|x.html", "image::|p.png|p.png", "image:|p.png|p.png", "xref:|other.adoc|other.adoc",
            "xref:|other.adoc#a|other.adoc#a", "xref:|other#a|other.adoc#a", "xref:|sub/other#a|sub/other.adoc#a",
            "xref:|v1.2/other#a|v1.2/other.adoc#a",
            "link:|dir/file|dir/file", "link:|a#b|a#b", "image::|a#b|a#b",
            "<<|other.adoc#a|other.adoc#a", "<<|other#a|other.adoc#a",
        ],
    )
    fun `an xref gets the file it names, with the extension Asciidoctor adds`(
        macro: String,
        target: String,
        rendered: String,
    ) {
        assertEquals(rendered, renderedValue(WrittenReference(macro, target, 0, 0)))
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = ["xref:|bare", "xref:|sub/guide", "xref:|#id", "<<|id", "<<|#id"])
    fun `an xref to an id names no file`(
        macro: String,
        target: String,
    ) {
        assertNull(renderedValue(WrittenReference(macro, target, 0, 0)))
    }

    @Test
    fun `macros are found per line with the offset of their target, the block image only at the line start`() {
        val text = "see xlink:a.html[x] <<b.adoc#c>>\nimage::p.png[] and image::q.png[]\n"
        val starts = listOf(0, text.indexOf('\n') + 1, text.length)

        val found = writtenReferences(text, starts).map { Triple(it.macro, it.target, it.start) }

        assertEquals(
            listOf(
                Triple("link:", "a.html", text.indexOf("a.html")),
                Triple("<<", "b.adoc#c", text.indexOf("b.adoc")),
                Triple("image::", "p.png", text.indexOf("p.png")),
            ),
            found,
        )
    }

    @Test
    fun `only anchors and images are references, other elements with an href are not`() {
        val body =
            """<p data-line="0"><link href="s.css"><a href="a">a</a><area href="m"><script src="s.js"></script></p>"""

        assertEquals(listOf("a"), renderedReferences(body).map { it.value })
    }
}
