package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** List markers, description lists, list continuations and hard line breaks. */
class AsciidocListsTest {
    private fun Highlighted.operators() =
        spans.filter { it.style == TokenStyle.OPERATOR }.map { text.substring(it.start, it.end) }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "*", "**", "***", "****", "*****", "-", ".", "..", "...", "....", ".....", "1.", "10.", "a.", "Z.", "i)",
            "iv)", "XII)", "10000000000.",
        ],
    )
    fun `list markers of every kind are operators`(marker: String) {
        val doc = adoc("intro\n\n$marker item text\n")
        // "...." and the like alone are delimiters, with a text after them they are markers
        doc.assertExactly(TokenStyle.OPERATOR, marker)
        doc.assertUnstyled("item text")
    }

    @Test
    fun `an indented list marker is an operator`() {
        adoc("  ** nested\n").assertExactly(TokenStyle.OPERATOR, "**")
    }

    @ParameterizedTest
    @ValueSource(strings = ["\t* item", " \t. item", "    1. item"])
    fun `a list marker after blanks of any kind is an operator`(line: String) {
        adoc("$line\n").assertExactly(TokenStyle.OPERATOR, line.trim().substringBefore(' '))
    }

    @Test
    fun `a description marker ends the marks around it`() {
        adoc("*a\nterm:: b*\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a list marker after a paragraph line starts an item`() {
        adoc("text\n* item\n").assertExactly(TokenStyle.OPERATOR, "*")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "*bold* x", "-item", "*", "-", "------x", "****** six", "------- x", "abc. x", "e.g. x", "1.x", "1 x",
            "a.b. x",
            "1) x", "II. x", "mix. x", "iv. x", "XML. Then", "-- x", "x * y", "i i) x", "(1) x", "1.) x",
        ],
    )
    fun `text that is no list item has no operator`(line: String) {
        adoc("intro\n\n$line\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @ParameterizedTest
    @ValueSource(strings = ["* [ ] todo", "* [x] done", "* [*] done", "- [ ] todo", "** [x] deep"])
    fun `a checklist item has its box in the operator`(line: String) {
        val box = line.substringBefore("] ") + "]"
        val doc = adoc("$line\n")
        doc.assertExactly(TokenStyle.OPERATOR, box)
        doc.assertUnstyled(line.substringAfter("] "))
    }

    @ParameterizedTest
    @ValueSource(strings = ["* [y] other", "* [] other", "* [x]other", "* [ x] other"])
    fun `a bracket that is no checkbox stays in the item text`(line: String) {
        adoc("$line\n").assertExactly(TokenStyle.OPERATOR, "*")
    }

    @Test
    fun `the text of a list item has its inline marks`() {
        val doc = adoc("* some *bold* text\n* *first* word\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*bold*")
        doc.assertExactly(TokenStyle.KEYWORD, "*first*")
        assertEquals(listOf("*", "*"), doc.operators())
    }

    @Test
    fun `marks do not pair across list items`() {
        adoc("* *a\n* b*\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a mark spans the lines of one list item`() {
        adoc("* some *bold\nmore* text\n").assertExactly(TokenStyle.KEYWORD, "*bold\nmore*")
    }

    @ParameterizedTest
    @CsvSource(
        "term:: definition, ::",
        "term::, ::",
        "term::: definition, :::",
        "term:::: definition, ::::",
        "term;; definition, ;;",
    )
    fun `a description list marker is an operator and the term stays prose`(
        line: String,
        marker: String,
    ) {
        val doc = adoc("$line\n")
        doc.assertExactly(TokenStyle.OPERATOR, marker)
        doc.assertUnstyled("term")
    }

    @Test
    fun `the term and the definition of a description list have their inline marks`() {
        val doc = adoc("the *term*:: and _its_ definition\n")
        doc.assertExactly(TokenStyle.KEYWORD, "*term*")
        doc.assertExactly(TokenStyle.TYPE, "_its_")
        doc.assertExactly(TokenStyle.OPERATOR, "::")
    }

    @ParameterizedTest
    @ValueSource(strings = [":: x", "term::definition", "term::::: x", "term;;; x", "term; x", ";; x", "a:b x"])
    fun `text that is no description list item has no operator`(line: String) {
        adoc("intro\n\n$line\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @Test
    fun `a macro before a description marker does not hide it`() {
        val doc = adoc("image::a.png[x] term:: def\n")
        doc.assertExactly(TokenStyle.OPERATOR, "::", 1)
        doc.assertExactly(TokenStyle.ATTRIBUTE, "image::a.png")
    }

    @Test
    fun `a list continuation is an operator`() {
        val doc = adoc("* item\n+\nattached paragraph\n")
        doc.assertExactly(TokenStyle.OPERATOR, "+")
        doc.assertUnstyled("attached paragraph")
    }

    @Test
    fun `a continuation line may be indented and ends a mark`() {
        val doc = adoc("* *item\n  +\nmore*\n")
        doc.assertExactly(TokenStyle.OPERATOR, "+")
        doc.assertNoStyle(TokenStyle.KEYWORD)
    }

    @ParameterizedTest
    @ValueSource(strings = ["+ x", "++", "+++", "+x+"])
    fun `a line that is no continuation has no operator`(line: String) {
        adoc("$line\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @Test
    fun `a plus at a line end after a blank is a hard line break`() {
        val doc = adoc("line one +\nline two\n")
        doc.assertExactly(TokenStyle.OPERATOR, "+")
        doc.assertUnstyled("line one")
    }

    @Test
    fun `a hard line break may be followed by blanks`() {
        adoc("line one +  \nline two\n").assertExactly(TokenStyle.OPERATOR, "+")
    }

    @Test
    fun `a hard line break ends a list item line too`() {
        val doc = adoc("* item +\nnext\n")
        assertEquals(listOf("*", "+"), doc.operators())
    }

    @ParameterizedTest
    @ValueSource(strings = ["a+", "a + b", "a ++", "1 +x"])
    fun `a plus that is no hard line break has no operator`(line: String) {
        adoc("$line\nnext\n").assertNoStyle(TokenStyle.OPERATOR)
    }
}
