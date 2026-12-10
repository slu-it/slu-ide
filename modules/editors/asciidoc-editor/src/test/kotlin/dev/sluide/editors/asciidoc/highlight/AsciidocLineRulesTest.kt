package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.TokenStyle
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test

/** Titles, attribute entries, block attribute lines and titles, comments, admonition labels and breaks. */
class AsciidocLineRulesTest {
    @ParameterizedTest
    @ValueSource(strings = ["= Title", "== Level 1", "=== Level 2", "==== Level 3", "===== Level 4", "====== Level 5"])
    fun `section titles of every level are keywords as a whole line`(title: String) {
        adoc("para\n\n$title\ntext").assertExactly(TokenStyle.KEYWORD, title)
    }

    @ParameterizedTest
    @ValueSource(strings = ["# Title", "## Two", "###### Six"])
    fun `Markdown-style titles are keywords too`(title: String) {
        adoc("$title\ntext").assertExactly(TokenStyle.KEYWORD, title)
    }

    @ParameterizedTest
    @ValueSource(strings = ["=Title", "======= Seven", "#Title", "####### Seven", " = Indented", "=  "])
    fun `a line that is not a section title has no style`(line: String) {
        adoc("$line\n").assertUnstyled(line.trim())
    }

    @Test
    fun `a title line in the middle of a paragraph is text`() {
        adoc("some text\n= Not a title\n").assertUnstyled("= Not a title")
    }

    @Test
    fun `an attribute entry has its name as a property and its value as a string`() {
        val doc = adoc(":author: Jane Doe\n:toc:\nText\n")
        doc.assertExactly(TokenStyle.PROPERTY, ":author:")
        doc.assertExactly(TokenStyle.STRING, "Jane Doe")
        doc.assertExactly(TokenStyle.PROPERTY, ":toc:")
    }

    @ParameterizedTest
    @ValueSource(strings = [":!toc:", ":toc!:", ":my-attr_1:"])
    fun `unset and odd attribute names are properties`(entry: String) {
        adoc("$entry\n").assertExactly(TokenStyle.PROPERTY, entry)
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["::", ":a:b", ":a b:", ":: x", ":!:", "key: value", "xyz:v:", "a:b: c", ":-a: x", ":a-b!!:"],
    )
    fun `a line that is not an attribute entry has no property`(line: String) {
        adoc("$line\n").assertUnstyled(line)
    }

    @ParameterizedTest
    @ValueSource(strings = [" \\", " +"])
    fun `an attribute value continues on the next line after a trailing marker`(marker: String) {
        val doc = adoc(":desc: first$marker\n  second$marker\n  third\nplain {not} text\n")
        doc.assertExactly(TokenStyle.STRING, "first$marker")
        doc.assertExactly(TokenStyle.STRING, "second$marker")
        doc.assertExactly(TokenStyle.STRING, "third")
        doc.assertUnstyled("plain")
    }

    @Test
    fun `an attribute value does not continue without the marker`() {
        val doc = adoc(":desc: first\nsecond\n")
        doc.assertExactly(TokenStyle.STRING, "first")
        doc.assertUnstyled("second")
    }

    @Test
    fun `a continued attribute value ends at a blank line`() {
        val doc = adoc(":desc: first \\\n\nsecond\n")
        doc.assertUnstyled("second")
    }

    @Test
    fun `an attribute entry in the middle of a paragraph is text`() {
        adoc("text\n:name: value\n").assertUnstyled(":name: value")
    }

    @ParameterizedTest
    @ValueSource(strings = ["[source,java]", "[[id]]", "[#id.role]", "[%header,cols=\"2*\"]", "[quote, Someone]"])
    fun `a block attribute line is an annotation`(line: String) {
        adoc("$line\ntext\n").assertExactly(TokenStyle.ANNOTATION, line)
    }

    @Test
    fun `a bracket line with text after the first closing bracket is no block attribute line`() {
        adoc("[a] and [b]\n").assertUnstyled("[a] and [b]")
    }

    @ParameterizedTest
    @ValueSource(strings = ["NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION"])
    fun `the label of an admonition attribute line is a builtin`(label: String) {
        val doc = adoc("[$label]\n====\ntext\n====\n")
        doc.assertExactly(TokenStyle.BUILTIN, label)
        doc.assertExactly(TokenStyle.ANNOTATION, "[")
        doc.assertExactly(TokenStyle.ANNOTATION, "]")
    }

    @Test
    fun `an admonition attribute line with more attributes keeps them annotated`() {
        val doc = adoc("[NOTE,caption=x]\ntext\n")
        doc.assertExactly(TokenStyle.BUILTIN, "NOTE")
        doc.assertExactly(TokenStyle.ANNOTATION, ",caption=x]")
    }

    @ParameterizedTest
    @ValueSource(strings = ["NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION"])
    fun `an admonition label at a paragraph start is a builtin`(label: String) {
        val doc = adoc("intro\n\n$label: Mind the gap.\n")
        doc.assertExactly(TokenStyle.BUILTIN, "$label:")
        doc.assertUnstyled("Mind the gap.")
    }

    @ParameterizedTest
    @ValueSource(strings = ["NOTE:\ntext", "NOTE:\tx", "NOTE:", "NOTE: "])
    fun `an admonition label may be followed by a tab or the end of the line`(text: String) {
        adoc(text).assertExactly(TokenStyle.BUILTIN, "NOTE:")
    }

    @Test
    fun `an admonition label in the middle of a sentence or paragraph is text`() {
        val doc = adoc("Please NOTE: this\nline\nNOTE: that\nand NOTE:x\n\nNOTES: a\nNOTE:b\n")
        doc.assertUnstyled("NOTE:", 0)
        doc.assertUnstyled("NOTE:", 1)
        doc.assertUnstyled("NOTE:", 2)
        doc.assertUnstyled("NOTES:")
        doc.assertUnstyled("NOTE:b")
    }

    @Test
    fun `an admonition label after a block title or attribute line is still at a paragraph start`() {
        adoc(".Title\nNOTE: x\n").assertExactly(TokenStyle.BUILTIN, "NOTE:")
    }

    @Test
    fun `a block title is an annotation`() {
        adoc(".Example title\ntext\n").assertExactly(TokenStyle.ANNOTATION, ".Example title")
    }

    @ParameterizedTest
    @ValueSource(strings = ["..", "...", ". item", ".", "..x", ".  x"])
    fun `a line starting with dots that is no block title has no annotation`(line: String) {
        adoc("$line\n").assertNoStyle(TokenStyle.ANNOTATION)
    }

    @Test
    fun `a dot line in the middle of a paragraph is no block title`() {
        adoc("text\n.not a title\n").assertUnstyled(".not a title")
    }

    @Test
    fun `a line comment is a comment`() {
        val doc = adoc("// a comment\ntext\n// another\n")
        doc.assertExactly(TokenStyle.COMMENT, "// a comment")
        doc.assertExactly(TokenStyle.COMMENT, "// another")
        doc.assertUnstyled("text")
    }

    @ParameterizedTest
    @ValueSource(strings = ["//", "//x", "// x", "//\tx"])
    fun `a double slash followed by anything but a slash is a comment`(comment: String) {
        adoc("$comment\ntext").assertExactly(TokenStyle.COMMENT, comment)
    }

    @Test
    fun `slashes with text after four of them are no comment block`() {
        adoc("//// x\nafter\n\n*bold*\n").assertNoStyle(TokenStyle.COMMENT)
    }

    @Test
    fun `a comment line in a paragraph does not end the marks around it`() {
        val doc = adoc("*bold\n// note\nmore*\n")
        doc.assertExactly(TokenStyle.COMMENT, "// note")
        doc.assertExactly(TokenStyle.KEYWORD, "*bold\n")
        doc.assertExactly(TokenStyle.KEYWORD, "\nmore*")
    }

    @ParameterizedTest
    @ValueSource(strings = ["/// not", "///", " // indented", "text // trailing"])
    fun `slashes that do not start a line comment have no style`(line: String) {
        adoc("$line\n").assertUnstyled(line.trim())
    }

    @Test
    fun `a comment block runs to its matching delimiter as one comment`() {
        val doc = adoc("before\n////\nhidden\n// inner\n////\nafter\n")
        doc.assertExactly(TokenStyle.COMMENT, "////\nhidden\n// inner\n////")
        doc.assertUnstyled("before")
        doc.assertUnstyled("after")
    }

    @Test
    fun `an unclosed comment block runs to the end of the text`() {
        val doc = adoc("a\n////\nhidden\nmore")
        doc.assertExactly(TokenStyle.COMMENT, "////\nhidden\nmore")
    }

    @Test
    fun `a comment block closes only with a line of the same length`() {
        val doc = adoc("/////\na\n////\nb\n/////\nafter")
        doc.assertExactly(TokenStyle.COMMENT, "/////\na\n////\nb\n/////")
        doc.assertUnstyled("after")
    }

    @Test
    fun `a comment block with windows line breaks keeps them out of the span`() {
        val doc = adoc("////\r\nhidden\r\n////\r\nafter")
        doc.assertExactly(TokenStyle.COMMENT, "////\r\nhidden\r\n////")
    }

    @ParameterizedTest
    @ValueSource(strings = ["'''", "''''", "<<<"])
    fun `thematic and page breaks are operators`(line: String) {
        adoc("text\n\n$line\n\nmore").assertExactly(TokenStyle.OPERATOR, line)
    }

    @ParameterizedTest
    @ValueSource(strings = ["''", "<<", "<<<<", "''' x"])
    fun `lines that are no break have no operator`(line: String) {
        adoc("$line\n").assertNoStyle(TokenStyle.OPERATOR)
    }
}
