package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.TokenStyle
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals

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
    fun `a closing bracket alone on a line is no block attribute line`() {
        adoc("text\n\n]\n").assertNoStyle(TokenStyle.ANNOTATION)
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
    @ValueSource(strings = ["NOTE:\tx", "NOTE:  x"])
    fun `an admonition label may be followed by a tab`(text: String) {
        adoc(text).assertExactly(TokenStyle.BUILTIN, "NOTE:")
    }

    @ParameterizedTest
    @ValueSource(strings = ["NOTE:\ntext", "NOTE:", "NOTE: ", "NOTE:\t"])
    fun `an admonition label alone on its line is no admonition`(text: String) {
        adoc(text).assertNoStyle(TokenStyle.BUILTIN)
    }

    @ParameterizedTest
    @ValueSource(strings = ["NOTE:b", "NOTE:: x", "NOTE  x", "NOTE x", "NOTE;x", "NOTE"])
    fun `a label without a colon and a blank after it is no admonition`(text: String) {
        adoc("intro\n\n$text\n").assertNoStyle(TokenStyle.BUILTIN)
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
    fun `three slashes on a later line are no comment block`() {
        adoc("text\n\n///\nafter\n").assertNoStyle(TokenStyle.COMMENT)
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
        adoc("intro\n\n$line\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @Test
    fun `a line that is no attribute entry because of a blank in its name is prose`() {
        adoc(":a b: *x*\n").assertExactly(TokenStyle.KEYWORD, "*x*")
    }

    @ParameterizedTest
    @ValueSource(strings = [":a: \\\nnext", ":a: b c\nnext"])
    fun `an attribute value continues only after a blank and a backslash or plus`(text: String) {
        val doc = adoc(text)
        doc.assertUnstyled("next")
    }

    @Test
    fun `an attribute value that is only a backslash is no continuation`() {
        val doc = adoc(":a: \\\nnext\n")
        doc.assertExactly(TokenStyle.STRING, "\\")
        doc.assertUnstyled("next")
    }

    @ParameterizedTest
    @ValueSource(strings = ["-x", "x-", "-a", "a-", "--x", "x--"])
    fun `short lines with hyphens are no breaks or delimiters`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @Test
    fun `lines with slashes and text are prose with inline marks`() {
        val doc = adoc("/// a *b*\n\n//// c *d*\n")
        doc.assertNoStyle(TokenStyle.COMMENT)
        doc.assertExactly(TokenStyle.KEYWORD, "*b*")
        doc.assertExactly(TokenStyle.KEYWORD, "*d*")
    }

    @ParameterizedTest
    @ValueSource(strings = ["= T\nAuthor <a@b.c>\n:toc: left\n", "= T\nA <a@b.c>\nv1.0, 2020\n:toc: left\n"])
    fun `the header entries after the author and revision lines are properties`(text: String) {
        adoc(text).assertExactly(TokenStyle.PROPERTY, ":toc:")
    }

    @Test
    fun `the header ends at the first blank line`() {
        val doc = adoc("= T\nAuthor\n\ntext\n:x: y\n")
        doc.assertNoStyle(TokenStyle.PROPERTY)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "ifdef::x[]", "ifndef::x[]", "ifeval::[1 == 1]", "endif::[]", "include::a.adoc[]", "ifdef::x,y[]",
        ],
    )
    fun `a preprocessor line leaves the paragraph start as it was`(directive: String) {
        val doc = adoc("$directive\n:a: b\n$directive\n== S\n")
        doc.assertExactly(TokenStyle.PROPERTY, ":a:")
        doc.assertExactly(TokenStyle.KEYWORD, "== S")
    }

    @Test
    fun `a preprocessor line inside a paragraph does not start a block`() {
        val doc = adoc("text\nifdef::x[]\n== S\n:a: b\n")
        doc.assertNoStyle(TokenStyle.PROPERTY)
        doc.assertUnstyled("== S")
    }

    @Test
    fun `an indented preprocessor line is text`() {
        val doc = adoc(" ifdef::x[]\n:a: b\n")
        doc.assertNoStyle(TokenStyle.PROPERTY)
    }

    @Test
    fun `a directive line has its macro name and target as an attribute`() {
        adoc("ifdef::env[]\n").assertExactly(TokenStyle.ATTRIBUTE, "ifdef::env")
    }

    @Test
    fun `a directive with text after its bracket is prose`() {
        adoc("include::a.adoc[] more\n:a: b\n").assertNoStyle(TokenStyle.PROPERTY)
    }

    @Test
    fun `a section title of a deeper level does not start a header`() {
        adoc("== A\ntext\n:x: y\n").assertNoStyle(TokenStyle.PROPERTY)
    }

    @ParameterizedTest
    @ValueSource(strings = ["=\tT\nAuthor\n:x: y\n", "# T\nAuthor\n:x: y\n"])
    fun `a level zero title with a tab or in the hash spelling starts a header`(text: String) {
        adoc(text).assertExactly(TokenStyle.PROPERTY, ":x:")
    }

    @ParameterizedTest
    @ValueSource(strings = [":: x *b*", ":a  *b*", ":a:b *b*", ":a b *b*"])
    fun `a colon line that is no attribute entry is prose`(text: String) {
        val doc = adoc("$text\n")
        doc.assertNoStyle(TokenStyle.PROPERTY)
        doc.assertExactly(TokenStyle.KEYWORD, "*b*")
    }

    @Test
    fun `an attribute entry may have a tab before its value`() {
        val doc = adoc(":a:\tvalue\n")
        doc.assertExactly(TokenStyle.PROPERTY, ":a:")
        doc.assertExactly(TokenStyle.STRING, "value")
    }

    @ParameterizedTest
    @ValueSource(strings = [":a: b\\\nnext", ":a: b+\nnext"])
    fun `an attribute value continues only after a blank before the backslash or plus`(text: String) {
        adoc("$text\n").assertUnstyled("next")
    }

    @ParameterizedTest
    @ValueSource(strings = ["a===", "x====", ";===", "a|==="])
    fun `a line with a table delimiter after another character is no delimiter`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @Test
    fun `a level zero title after a block starts no header`() {
        val doc = adoc("Intro.\n\n= Part Title\nfirst line\n:not: entry\nNOTE: x\n== Not a title")
        doc.assertExactly(TokenStyle.KEYWORD, "= Part Title")
        doc.assertNoStyle(TokenStyle.PROPERTY)
        doc.assertNoStyle(TokenStyle.BUILTIN)
        doc.assertUnstyled("== Not a title")
    }

    @ParameterizedTest
    @ValueSource(strings = ["----\nx\n----", "<<<", "[source]\n----\nx\n----", "== S"])
    fun `a level zero title after any other block starts no header`(block: String) {
        val doc = adoc("$block\n\n= T\nAuthor\n:not: entry\n")
        doc.assertNoStyle(TokenStyle.PROPERTY)
    }

    @Test
    fun `comments, entries, attribute lines and directives before the title leave the header open`() {
        val doc = adoc("// c\n:a: b\n[x]\n.t\nifdef::x[]\n\n= T\nAuthor\n:y: z\n")
        doc.assertExactly(TokenStyle.PROPERTY, ":y:")
    }

    @Test
    fun `an underlined title is a title and does not open a block`() {
        val doc = adoc("Underlined Title\n----------------\n\nSome text.\n\n== Next\n")
        doc.assertExactly(TokenStyle.KEYWORD, "Underlined Title")
        doc.assertExactly(TokenStyle.KEYWORD, "----------------")
        doc.assertUnstyled("Some text.")
        doc.assertExactly(TokenStyle.KEYWORD, "== Next")
        doc.assertNoStyle(TokenStyle.OPERATOR)
        doc.assertNoStyle(TokenStyle.STRING)
    }

    @ParameterizedTest
    @ValueSource(strings = ["=", "-", "~", "^", "+"])
    fun `every underline character makes a title`(underline: String) {
        val doc = adoc("Title\n${underline.repeat(5)}")
        doc.assertExactly(TokenStyle.KEYWORD, "Title")
        doc.assertExactly(TokenStyle.KEYWORD, underline.repeat(5))
    }

    @ParameterizedTest
    @ValueSource(ints = [4, 5, 6])
    fun `an underline one character off the title is still its underline`(length: Int) {
        adoc("Title\n${"-".repeat(length)}\n").assertExactly(TokenStyle.KEYWORD, "-".repeat(length))
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 2, 3, 7, 8])
    fun `an underline two or more characters off the title is none`(length: Int) {
        adoc("Title\n${"-".repeat(length)}\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `an underline of mixed characters or another character is none`() {
        adoc("Title\n--~--\n").assertNoStyle(TokenStyle.KEYWORD)
        adoc("Title\n*****\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `a title length counts characters, not code units`() {
        adoc("😀😀 a\n~~~~\n").assertExactly(TokenStyle.KEYWORD, "~~~~")
    }

    @ParameterizedTest
    @ValueSource(strings = [". x\n---", "...\n---", "-- \n---", "* \n---", "\t \n---", "!!!\n---", "###\n---"])
    fun `text that is no title text is not underlined`(text: String) {
        adoc("$text\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `the second line of a paragraph over an underline is no title`() {
        val doc = adoc("first\nsecond\n------\ncode\n------\n")
        doc.assertNoStyle(TokenStyle.KEYWORD)
        doc.assertExactly(TokenStyle.STRING, "code")
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["[[id]]", ".Block title", ":a: b", "[quote]", "ifdef::x[]", "// comment", "include::a.adoc[]"],
    )
    fun `block metadata and directives before a title leave the block start open`(before: String) {
        adoc("$before\nTitle\n-----\n").assertExactly(TokenStyle.KEYWORD, "Title")
    }

    @Test
    fun `an underlined title of four characters is a title and not a listing`() {
        val doc = adoc("Text\n----\nafter\n")
        doc.assertExactly(TokenStyle.KEYWORD, "Text")
        doc.assertExactly(TokenStyle.KEYWORD, "----")
        doc.assertNoStyle(TokenStyle.OPERATOR)
        doc.assertUnstyled("after")
    }

    @Test
    fun `a listing delimiter after a blank line still opens a block`() {
        val doc = adoc("Text\n\n----\ncode\n----\n")
        doc.assertNoStyle(TokenStyle.KEYWORD)
        doc.assertExactly(TokenStyle.STRING, "code")
    }

    @Test
    fun `an underlined level zero title starts the document header`() {
        adoc("Doc Title\n=========\nAuthor\n:toc: left\n").assertExactly(TokenStyle.PROPERTY, ":toc:")
    }

    @Test
    fun `an underlined title closes the header like other titles`() {
        adoc("Part\n~~~~\nfirst\n:not: entry\n").assertNoStyle(TokenStyle.PROPERTY)
    }

    @Test
    fun `a paragraph line before an underlined title line keeps it in the paragraph`() {
        adoc("para\nTitle\n-----\n").assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `an attribute entry over a dashed line is an entry and not a title`() {
        val doc = adoc(":a: b\n-----\n")
        doc.assertExactly(TokenStyle.PROPERTY, ":a:")
        doc.assertNoStyle(TokenStyle.KEYWORD)
    }

    @Test
    fun `an underlined title has the two lines as its only spans, also with marks in its text`() {
        val doc = adoc("Use *b* now\n-----------\n")
        assertEquals(
            listOf(HighlightSpan(0, 11, TokenStyle.KEYWORD), HighlightSpan(12, 23, TokenStyle.KEYWORD)),
            doc.spans,
        )
    }

    @Test
    fun `an underlined level zero title after a block starts no header`() {
        val doc = adoc("Intro.\n\nPart\n====\nfirst\n:not: entry\n")
        doc.assertNoStyle(TokenStyle.PROPERTY)
    }
}
