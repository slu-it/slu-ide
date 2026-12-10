package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** The cells of `|===` tables: separators, cell specs, prose cells and AsciiDoc cells. */
class AsciidocTablesTest {
    private fun Highlighted.operators() =
        spans.filter { it.style == TokenStyle.OPERATOR }.map { text.substring(it.start, it.end) }

    @Test
    fun `the separators of the cells are operators`() {
        val doc = adoc("|===\n|a |b\n|c |d\n|===\n")
        assertEquals(listOf("|===", "|", "|", "|", "|", "|==="), doc.operators())
        doc.assertUnstyled("a ")
    }

    @ParameterizedTest
    @ValueSource(strings = ["2+|", ".3+^.^|", "a|", "h|", "3*|", "^.>m|", "2.3+|", "e|", "s|", "l|", "d|", "v|"])
    fun `a cell spec before its separator is one operator with it`(spec: String) {
        val doc = adoc("|===\n|x $spec y\n|===\n")
        assertEquals(listOf("|===", "|", spec, "|==="), doc.operators())
    }

    @Test
    fun `a cell spec at the start of a line is found`() {
        val doc = adoc("|===\n2+|x\n|===\n")
        assertEquals(listOf("|===", "2+|", "|==="), doc.operators())
    }

    @ParameterizedTest
    @ValueSource(strings = ["|1|2|3", "|ab|c", "|x2|y"])
    fun `characters of a spec right after a separator or a word are cell text`(row: String) {
        val doc = adoc("|===\n$row\n|===\n")
        assertEquals(listOf("|===") + List(row.count { it == '|' }) { "|" } + "|===", doc.operators())
    }

    @Test
    fun `a cell whose text only ends in a is no AsciiDoc cell`() {
        val doc = adoc("|===\n|xa|== not a title\n|===\n")
        doc.assertNoStyle(TokenStyle.KEYWORD)
        assertEquals(listOf("|===", "|", "|", "|==="), doc.operators())
    }

    @ParameterizedTest
    @ValueSource(strings = ["h|", "2+|", "e|", "s|", "l|", "m|", "v|", "d|", "^.>|"])
    fun `a cell with a spec of another style is a prose cell`(spec: String) {
        val doc = adoc("|===\n$spec== not a title\n|===\n")
        doc.assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `AsciiDoc cells nest their source blocks of AsciiDoc to a fixed depth`() {
        lateinit var self: AsciidocHighlighter
        self = AsciidocHighlighter { if (it == "asciidoc") self else null }
        val text =
            "|===\na|\n[source,asciidoc]\n----\n== T1\n[source,asciidoc]\n-----\n== T2\n[source,asciidoc]\n------\n" +
                "== T3\n[source,asciidoc]\n-------\n== T4\n-------\n------\n-----\n----\n|===\n"
        val doc = Highlighted(text, self)
        doc.assertExactly(TokenStyle.KEYWORD, "== T1")
        doc.assertExactly(TokenStyle.KEYWORD, "== T2")
        assertEquals(setOf(TokenStyle.STRING), doc.stylesOf("== T3"))
    }

    @Test
    fun `an escaped separator is cell text`() {
        val doc = adoc("|===\n|a \\| b |c\n|===\n")
        assertEquals(listOf("|===", "|", "|", "|==="), doc.operators())
    }

    @Test
    fun `the text of a cell has its inline marks`() {
        val doc = adoc("|===\n|*bold* |_it_ {name}\n|===\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*bold*")
        doc.assertExactly(TokenStyle.TYPE, "_it_")
        doc.assertExactly(TokenStyle.PROPERTY, "{name}")
    }

    @Test
    fun `a mark does not span cells`() {
        adoc("|===\n|*a |b*\n|===\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a mark spans the lines of a cell but not a blank line`() {
        adoc("|===\n|*a\nb* c\n|===\n").assertExactly(TokenStyle.KEYWORD, "*a\nb*")
        adoc("|===\n|*a\n\nb* c\n|===\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a plain cell is no block`() {
        val doc = adoc("|===\n|== not a title\n|* not an item\n|===\n")
        doc.assertNoStyle(TokenStyle.KEYWORD)
        assertEquals(listOf("|===", "|", "|", "|==="), doc.operators())
    }

    @Test
    fun `the content of an AsciiDoc cell is highlighted as AsciiDoc`() {
        val doc = adoc("|===\na|\n== Title\n\n* item\n\n----\ncode\n----\n|plain\n|===\n")
        doc.assertExactly(TokenStyle.KEYWORD, "== Title")
        doc.assertExactly(TokenStyle.STRING, "code")
        assertEquals(listOf("|===", "a|", "*", "----", "----", "|", "|==="), doc.operators())
    }

    @Test
    fun `a nested table inside an AsciiDoc cell has its own separators`() {
        val doc = adoc("|===\na|\n!===\n!x !y\n!===\n|===\n")
        assertEquals(listOf("|===", "a|", "!===", "!", "!", "!===", "|==="), doc.operators())
    }

    @Test
    fun `an AsciiDoc cell ends at the next separator`() {
        val doc = adoc("|===\na|*x* |*y*\n|===\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*x*", 0)
        doc.assertExactly(TokenStyle.KEYWORD, "*y*", 0)
        assertEquals(listOf("|===", "a|", "|", "|==="), doc.operators())
    }

    @Test
    fun `a cell of a CSV or DSV table has no styles`() {
        val doc = adoc(",===\n*a*,b\n,===\n")
        doc.assertNoStyle(TokenStyle.KEYWORD)
        assertEquals(listOf(",===", ",==="), doc.operators())
    }

    @Test
    fun `an unclosed table runs to the end of the text`() {
        val doc = adoc("|===\n|a |*b*\n")
        assertEquals(listOf("|===", "|", "|"), doc.operators())
        doc.assertExactly(TokenStyle.KEYWORD, "*b*")
    }

    @Test
    fun `a table delimiter of another length does not close the table`() {
        val doc = adoc("|===\n|a\n|====\n|b\n|===\nafter *x*\n")
        assertEquals(listOf("|===", "|", "|", "|", "|==="), doc.operators())
        doc.assertExactly(TokenStyle.KEYWORD, "*x*")
    }
}
