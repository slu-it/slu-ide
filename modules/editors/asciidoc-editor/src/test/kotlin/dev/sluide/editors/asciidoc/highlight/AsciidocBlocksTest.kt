package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.TokenStyle
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test

/** Delimited blocks: delimiter lines, verbatim and passthrough content, backtick fences, tables' delimiters. */
class AsciidocBlocksTest {
    @ParameterizedTest
    @ValueSource(
        strings =
            [
                "----", "------", "....", ".....", "====", "======", "****", "____", "++++", "--",
                "|===", "|====", ",===", ":===", "!===",
            ],
    )
    fun `delimiter lines are operators`(delimiter: String) {
        adoc("text\n\n$delimiter\ntext\n$delimiter\n").assertExactly(TokenStyle.OPERATOR, delimiter)
    }

    @ParameterizedTest
    @ValueSource(strings = ["---", "...", "===", "***", "___", "+++", "-", "|==", "-- x", "---- x", "|===x", "=-=-"])
    fun `lines that are no delimiters have no operator`(line: String) {
        adoc("intro\n\n$line\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @Test
    fun `a delimiter may be followed by blanks`() {
        adoc("====  \ntext\n").assertExactly(TokenStyle.OPERATOR, "====")
    }

    @Test
    fun `a delimiter must start at the line start`() {
        adoc(" ----\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @ParameterizedTest
    @ValueSource(strings = ["----", "....", "++++"])
    fun `the content of a verbatim or passthrough block is one string`(delimiter: String) {
        val content = "// no *comment*\n= no title\n\n[no] {attr} <<x>>"
        val doc = adoc("some text\n$delimiter\n$content\n$delimiter\nafter *x*\n")
        doc.assertExactly(TokenStyle.STRING, content)
        doc.assertExactly(TokenStyle.OPERATOR, delimiter, 0)
        doc.assertExactly(TokenStyle.OPERATOR, delimiter, 1)
    }

    @Test
    fun `a verbatim block closes only with a delimiter of the same length`() {
        val doc = adoc("----\na\n------\n--\nb\n----\nafter\n")
        doc.assertExactly(TokenStyle.STRING, "a\n------\n--\nb")
        doc.assertUnstyled("after")
    }

    @Test
    fun `a longer verbatim delimiter holds a shorter one as content`() {
        val doc = adoc("------\na\n----\nb\n------\n")
        doc.assertExactly(TokenStyle.STRING, "a\n----\nb")
    }

    @ParameterizedTest
    @ValueSource(strings = ["----", "....", "++++"])
    fun `an unclosed block runs to the end of the text and only its content changes`(delimiter: String) {
        val doc = adoc("before\n$delimiter\nrest\nof it\n")
        doc.assertExactly(TokenStyle.STRING, "rest\nof it")
        doc.assertUnstyled("before")
    }

    @Test
    fun `windows line breaks stay out of the content and the delimiters`() {
        val doc = adoc("----\r\ncode\r\nmore\r\n----\r\nafter")
        doc.assertExactly(TokenStyle.STRING, "code\r\nmore")
        doc.assertExactly(TokenStyle.OPERATOR, "----", 1)
    }

    @Test
    fun `an empty block has no string`() {
        adoc("----\n----\n").assertNoStyle(TokenStyle.STRING)
    }

    @Test
    fun `a closing delimiter may be followed by blanks`() {
        val doc = adoc("----\ncode\n----  \nafter\n")
        doc.assertExactly(TokenStyle.OPERATOR, "----", 1)
        doc.assertUnstyled("after")
    }

    @Test
    fun `the content of an example block is highlighted as AsciiDoc`() {
        val doc = adoc("====\n== Title\n// comment\n====\n")
        doc.assertExactly(TokenStyle.KEYWORD, "== Title")
        doc.assertExactly(TokenStyle.COMMENT, "// comment")
    }

    @Test
    fun `a delimiter line interrupts a paragraph`() {
        val doc = adoc("some text\n----\ncode\n----\n")
        doc.assertExactly(TokenStyle.STRING, "code")
    }

    @Test
    fun `a backtick fence has operator fence lines and a string content`() {
        val doc = adoc("```\ncode *x*\n```\nafter\n")
        doc.assertExactly(TokenStyle.OPERATOR, "```", 0)
        doc.assertExactly(TokenStyle.OPERATOR, "```", 1)
        doc.assertExactly(TokenStyle.STRING, "code *x*")
        doc.assertUnstyled("after")
    }

    @Test
    fun `a backtick fence with a language names it in the operator line`() {
        val doc = adoc("```nope\ncode\n```\n")
        doc.assertExactly(TokenStyle.OPERATOR, "```nope")
        doc.assertExactly(TokenStyle.STRING, "code")
    }

    @Test
    fun `a backtick fence closes with exactly three backticks`() {
        val doc = adoc("```\na\n````\nb\n```\nafter")
        doc.assertExactly(TokenStyle.STRING, "a\n````\nb")
        doc.assertUnstyled("after")
    }

    @Test
    fun `a line of three other characters does not close a fence`() {
        adoc("```\nabc\nx\n```\n").assertExactly(TokenStyle.STRING, "abc\nx")
    }

    @Test
    fun `four backticks open no fence`() {
        adoc("````\na\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @Test
    fun `a title after a fence is a title`() {
        adoc("```\nx\n```\n== T").assertExactly(TokenStyle.KEYWORD, "== T")
    }

    @Test
    fun `table delimiters with colons and commas are operators and their content has no style`() {
        for (delimiter in listOf(":===", ",===")) {
            val doc = adoc("$delimiter\na\n$delimiter\n")
            doc.assertExactly(TokenStyle.OPERATOR, delimiter, 0)
            doc.assertExactly(TokenStyle.OPERATOR, delimiter, 1)
            doc.assertUnstyled("a")
        }
    }

    @Test
    fun `a backtick fence line with backticks in its info is no fence`() {
        adoc("```a`b\ncode\n").assertNoStyle(TokenStyle.STRING)
    }

    @Test
    fun `two backticks are no fence`() {
        adoc("``\ncode\n").assertNoStyle(TokenStyle.OPERATOR)
    }

    @Test
    fun `an unclosed fence runs to the end of the text`() {
        adoc("```\nrest\nof it").assertExactly(TokenStyle.STRING, "rest\nof it")
    }

    @ParameterizedTest
    @ValueSource(strings = ["|===", ",===", ":===", "!==="])
    fun `the content of a table block of any kind runs to the exact closing line`(delimiter: String) {
        val doc = adoc("$delimiter\n= not a title\n$delimiter=\n$delimiter\nafter\n")
        doc.assertExactly(TokenStyle.OPERATOR, delimiter, 0)
        doc.assertNoStyle(TokenStyle.KEYWORD)
        doc.assertNoStyle(TokenStyle.STRING)
    }
}
