package dev.sluide.editors.asciidoc.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class PostPassTest {
    @Test
    fun `line roles become data-line and Asciidoctor's whitespace stays`() {
        assertEquals(
            "<div class=\"paragraph\" data-line=\"0\">\n<p>x</p>\n</div>",
            PostPass.apply("<div class=\"paragraph sluide-line-0\">\n<p>x</p>\n</div>", null),
        )
    }

    @Test
    fun `a class attribute that held only line roles is dropped`() {
        assertEquals(
            "<div data-line=\"3\"><p>x</p></div>",
            PostPass.apply("<div class=\"sluide-line-3\"><p>x</p></div>", null),
        )
    }

    @Test
    fun `the title line goes on a leading h1 only`() {
        assertEquals("<h1 data-line=\"4\">T</h1>", PostPass.apply("<h1>T</h1>", 4))
        assertEquals(
            "<h1>T</h1><div data-line=\"2\"></div>",
            PostPass.apply("<h1>T</h1><div class=\"sluide-line-2\"></div>", null),
        )
        assertEquals(
            "<div data-line=\"0\"></div><h1>T</h1>",
            PostPass.apply("<div class=\"sluide-line-0\"></div><h1>T</h1>", 5),
        )
        assertEquals("", PostPass.apply("", 0))
    }

    @Test
    fun `a column width moves to the width attribute and other column styles stay`() {
        val html = "<table><colgroup><col style=\"color: red\"><col style=\"width: 25%;\"></colgroup></table>"

        assertEquals(
            "<table><colgroup><col style=\"color: red\"><col width=\"25%\"></colgroup></table>",
            PostPass.apply(html, null),
        )
    }
}
