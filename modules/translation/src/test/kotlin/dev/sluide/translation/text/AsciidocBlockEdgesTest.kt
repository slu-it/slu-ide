package dev.sluide.translation.text

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals

/** Block edges of the AsciiDoc mode: what a table, a list and a fence hold, and the ends of the line markers. */
class AsciidocBlockEdgesTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("blocks")
    fun `the lines of these blocks reach the model or stay out as the rules say`(
        name: String,
        text: String,
        translatable: List<String>,
    ) {
        assertEquals(translatable, sentences(text, Markup.ASCIIDOC), name)
        assertRoundTrip(text, Markup.ASCIIDOC)
    }

    private companion object {
        fun case(
            name: String,
            text: String,
            vararg translatable: String,
        ) = Arguments.of(name, text, translatable.toList())

        @JvmStatic
        fun blocks() =
            listOf(
                case(
                    "a listing in a table cell stays out",
                    "|===\na|\n[source,java]\n----\nString name = user.getName();\n----\n|===\nAfter.",
                    "After.",
                ),
                case("a listing in a table is followed by cells", "|===\n|a\n----\ncode\n----\n|b\n|===", "a", "b"),
                case("a literal block in a table stays out", "|===\n|a\n....\ncode\n....\n|b\n|===", "a", "b"),
                case("a passthrough block in a table stays out", "|===\n|a\n++++\n<b>x</b>\n++++\n|b\n|===", "a", "b"),
                case("a comment block in a table stays out", "|===\n|a\n////\nnote\n////\n|b\n|===", "a", "b"),
                case("a comment line in a table stays out", "|===\n|a\n// comment\n|b\n|===", "a", "b"),
                case("an include in a table stays out", "|===\n|a\ninclude::rows.adoc[]\n|b\n|===", "a", "b"),
                case("an image block in a table stays out", "|===\n|a\nimage::pic.png[Alt text]\n|b\n|===", "a", "b"),
                case(
                    "a source paragraph in a table stays out, up to the end of the table",
                    "|===\na|\n[source]\ncode line\n|===\nAfter.",
                    "After.",
                ),
                case(
                    "a source paragraph in a table stays out, up to a blank line",
                    "|===\na|\n[source]\ncode line\n\n|next\n|===",
                    "next",
                ),
                case("a style line in a table that is no source style", "|===\n|a\n[cols=2]\n|b\n|===", "a", "b"),
                case(
                    "a source style survives a blank line",
                    "[source,java]\n\nString name = user.getName();\nreturn name;\n\nAfter.",
                    "After.",
                ),
                case("a style then a title then code", "[source]\n.Title\ncode here", "Title"),
                case("a number at the end of the text is no list marker", "Total:\n42", "Total: 42"),
                case("an angle bracket and a number at the end of the text", "See:\n<12", "See: <12"),
                case("a number and a paren is no list marker", "1) First", "1) First"),
                case("an angle bracket number closed wrongly is no callout", "<1] note", "<1] note"),
                case("a callout is a list marker", "<1> note", "note"),
                case("a numbered item is a list marker", "12. note", "note"),
                case("a word before the pipe is no cell spec", "|===\n|One two|Three\n|===", "One two", "Three"),
                case("a line ending in a bracket in a table is a cell", "|===\n|a [b]\n|===", "a [b]"),
                case("a line starting with a bracket in a table is a cell", "|===\n[a b\n|===", "[a b"),
                case(
                    "a style that is no source style does not make code",
                    "|===\n|a\n[cols=2]\nplain text\n|===",
                    "a",
                    "plain text",
                ),
                case("a cell after a source style is a cell", "|===\na|\n[source]\n|b\n|===", "b"),
                case(
                    "a source paragraph of two lines ends with the table",
                    "|===\na|\n[source]\ncode 1\ncode 2\n|===\nIntro line\nmore",
                    "Intro line more",
                ),
                case(
                    "a block macro in capitals in a table stays out",
                    "|===\n|a\nINCLUDE::rows.adoc[]\n|b\n|===",
                    "a",
                    "b",
                ),
                case(
                    "a block macro ends the paragraph",
                    "Line one\nimage::pic.png[Alt]\nline two",
                    "Line one",
                    "line two",
                ),
                case("a lone plus after a term is text", "term:: +\nnext line", "term", "+ next line"),
                case(
                    "a description without text is followed by a paragraph",
                    "term::\nnext line\nmore",
                    "term",
                    "next line more",
                ),
                case(
                    "a titled source block in a table stays out, the cells after it are read",
                    "|===\na|\n[source,java]\n.Example code\n----\nint a = 1;\n\nint b = 2;\n----\n|More prose cell\n|===\n\nAfter the table.\n",
                    "Example code",
                    "More prose cell",
                    "After the table.",
                ),
                case(
                    "a cell ends a source paragraph in a table",
                    "|===\na|\n[source]\nint x = 1;\n|Next cell prose here.\n|===",
                    "Next cell prose here.",
                ),
                case(
                    "a fence ends a source paragraph in a table",
                    "|===\na|\n[source]\nint x = 1;\n----\nint y;\n----\n|b\n|===",
                    "b",
                ),
                case(
                    "a source style does not outlive its table",
                    "|===\n|A\n[source]\n|B\n|===\n\nAfter the table.\n\nAnd later prose.\n",
                    "A",
                    "B",
                    "After the table.",
                    "And later prose.",
                ),
                case(
                    "a source style in a table that ends with it does not outlive the table",
                    "|===\na|\n[source]\ncode\n|===\n\nAfter the table.",
                    "After the table.",
                ),
                case("a section title after a source style is a title", "[source]\n\n== Next Section", "Next Section"),
                case("a backtick fence in a table stays out", "|===\n|a\n```\ncode\n```\n|b\n|===", "a", "b"),
                case(
                    "an indented line after a continuation is a literal",
                    "* item one\n+\n  indented after continuation",
                    "item one",
                ),
                case(
                    "a fence ends a source paragraph outside a table",
                    "[source,java]\nint a = 1;\n----\nint b = 2;\n\nint c = 3;\n----\n\nAfter the block.\n",
                    "After the block.",
                ),
                case(
                    "a fence ends an indented literal paragraph",
                    "Intro:\n\n  \$ run it\n----\nout 1\n\nout 2\n----\n\nAfter the block.\n",
                    "Intro:",
                    "After the block.",
                ),
                case(
                    "a backtick fence ends a source paragraph outside a table",
                    "[source]\nint a = 1;\n```\nint b = 2;\n\nint c = 3;\n```\n\nAfter the block.\n",
                    "After the block.",
                ),
                case(
                    "an indented fence stays in an indented literal paragraph",
                    "Intro:\n\n  \$ run it\n  ----\nout 1\n\nAfter.",
                    "Intro:",
                    "After.",
                ),
                case(
                    "an indented line after a closing fence is a literal",
                    "* step\n+\n----\ncode\n----\n  indented after close",
                    "step",
                ),
                case(
                    "a fence ends a source paragraph in a table, a plain cell line follows",
                    "|===\na|\n[source]\ncode\n----\nint y;\n----\nplain cell text\n|===",
                    "plain cell text",
                ),
                case(
                    "a backtick fence ends a source paragraph in a table, a plain cell line follows",
                    "|===\na|\n[source]\ncode\n```java\nint y;\n```\nplain cell text\n|===",
                    "plain cell text",
                ),
                case(
                    "a backtick fence with a language in a table stays out",
                    "|===\n|a\n```java\ncode\n```\n|b\n|===",
                    "a",
                    "b",
                ),
                case("a cell spec in the middle of a row", "|===\n|One 2+|Two\n|===", "One", "Two"),
                case(
                    "an indented paragraph under a list item is a literal",
                    "* Install it:\n\n  npm install the-package",
                    "Install it:",
                ),
                case("an indented paragraph after a block title is a literal", ".Title\n  indented code", "Title"),
                case("an indented paragraph after an example delimiter is a literal", "====\n  indented code\n===="),
                case("an indented paragraph after a sidebar delimiter is a literal", "****\n  indented code\n****"),
                case("an indented list item after a blank line is an item", "* a\n\n  * nested", "a", "nested"),
                case(
                    "an indented description keeps being text",
                    "term::\n\n  The description",
                    "term",
                    "The description",
                ),
                case(
                    "the text after a description is a literal when indented again",
                    "term::\n\n  The description\n\n  literal here",
                    "term",
                    "The description",
                ),
                case(
                    "a backtick fence with a language holds code with a blank line",
                    "```java\nString name = user.getName();\n\nreturn name.trim();\n```\nAfter.",
                    "After.",
                ),
                case("a backtick fence holds code", "```\ncode here\n```\nAfter.", "After."),
                case("four backticks are no fence", "````\nNot code here.\n````\nAfter.", "[1] After."),
                case("backticks around a word on a line are no fence", "```code``` here", "[1] here"),
                case("an unclosed backtick fence holds the rest", "Before.\n```\ncode here\nmore", "Before."),
            )
    }
}
