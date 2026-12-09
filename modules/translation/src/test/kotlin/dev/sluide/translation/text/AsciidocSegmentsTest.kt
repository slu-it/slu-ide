package dev.sluide.translation.text

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals

class AsciidocSegmentsTest {
    /** AsciiDoc whose [translatable] sentences are the only text that reaches the model. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("blocks")
    fun `block rules keep what is not prose and translate the rest`(
        name: String,
        text: String,
        translatable: List<String>,
    ) {
        assertEquals(translatable, sentences(text, Markup.ASCIIDOC), name)
        assertRoundTrip(text, Markup.ASCIIDOC)
    }

    @Test
    fun `markers stay in place around the translated text`() {
        val text = "== Heading\n.Block title\n* [x] Done item\n. First\nNOTE: Careful here\nterm:: The meaning\n"
        val segments = TranslationText.segments(text, Markup.ASCIIDOC)

        val result = TranslationText.assemble(text, segments) { it.text.uppercase() }

        assertEquals(
            "== HEADING\n.BLOCK TITLE\n* [x] DONE ITEM\n. FIRST\nNOTE: CAREFUL HERE\nTERM:: THE MEANING\n",
            result,
        )
    }

    @Test
    fun `table cells are translated one by one, the specs and padding stay`() {
        val text = "[%header,cols=\"2*\"]\n|===\n| Name  | Value\n2+| Wide cell\na| Cell | Other\n|===\n"
        val segments = TranslationText.segments(text, Markup.ASCIIDOC)

        val result = TranslationText.assemble(text, segments) { it.text.uppercase() }

        assertEquals(
            "[%header,cols=\"2*\"]\n|===\n| NAME  | VALUE\n2+| WIDE CELL\na| CELL | OTHER\n|===\n",
            result,
        )
    }

    @Test
    fun `a paragraph that wraps over lines is one sentence with a space for each break`() {
        val text = "It was a long\nsentence that wraps\n   over three lines. Next one."
        val segments = TranslationText.segments(text, Markup.ASCIIDOC)

        assertEquals(
            listOf("It was a long sentence that wraps over three lines.", "Next one."),
            segments.filterIsInstance<Segment.Sentence>().map { it.text },
        )
        assertRoundTrip(text, Markup.ASCIIDOC)
    }

    @Test
    fun `a hard line break ends the paragraph and stays verbatim`() {
        val text = "First line +\nSecond line +\nThird line"
        val segments = TranslationText.segments(text, Markup.ASCIIDOC)

        assertEquals(listOf("First line", "Second line", "Third line"), sentences(text, Markup.ASCIIDOC))
        assertEquals(
            "FIRST LINE +\nSECOND LINE +\nTHIRD LINE",
            TranslationText.assemble(text, segments) { it.text.uppercase() },
        )
    }

    companion object {
        @JvmStatic
        fun blocks() =
            listOf(
                Arguments.of(
                    "section titles keep the marker",
                    "= Title\n\n== Sub title\n=== Third",
                    listOf("Title", "Sub title", "Third"),
                ),
                Arguments.of(
                    "a header after the title is kept",
                    "= Title\nJane Doe <jane@example.org>\nv1.0, 2026-01-01: remark text\n:toc:\n\nBody text.",
                    listOf("Title", "Body text."),
                ),
                Arguments.of(
                    "a second level-0 title opens no header",
                    "Intro text.\n\n= Late title\nAuthor line here.",
                    listOf("Intro text.", "Late title", "Author line here."),
                ),
                Arguments.of(
                    "attribute entries are kept",
                    "Intro.\n\n:name: A value here.\n:name!:\n:!name:\n:long: first \\\ncontinued here.\n\nAfter.",
                    listOf("Intro.", "After."),
                ),
                Arguments.of(
                    "block attribute lines are kept",
                    "[NOTE]\n[[id]]\n[#id.role]\n[%header,cols=\"2*\"]\n\nProse here.",
                    listOf("Prose here."),
                ),
                Arguments.of(
                    "a block title keeps the dot",
                    ".Some title\nProse here.",
                    listOf("Some title", "Prose here."),
                ),
                Arguments.of(
                    "an ordered item is no block title",
                    ". First item\n.. Second item",
                    listOf("First item", "Second item"),
                ),
                Arguments.of(
                    "comment lines are kept",
                    "// a comment. with text\nProse here.\n//another",
                    listOf("Prose here."),
                ),
                Arguments.of(
                    "a comment block is kept",
                    "Before.\n////\nhidden. text\n\nmore\n////\nAfter.",
                    listOf("Before.", "After."),
                ),
                Arguments.of(
                    "a listing block is kept",
                    "Before.\n----\ncode. here\n\nmore code\n----\nAfter.",
                    listOf("Before.", "After."),
                ),
                Arguments.of(
                    "a literal block is kept",
                    "Before.\n....\nliteral. text\n....\nAfter.",
                    listOf("Before.", "After."),
                ),
                Arguments.of(
                    "a passthrough block is kept",
                    "Before.\n++++\n<b>raw</b>. text\n++++\nAfter.",
                    listOf("Before.", "After."),
                ),
                Arguments.of(
                    "a longer delimiter closes only with the same line",
                    "-----\ncode\n----\nmore code\n-----\nAfter.",
                    listOf("After."),
                ),
                Arguments.of(
                    "the prose in example, sidebar, quote and open blocks is translated",
                    "====\nExample prose.\n====\n\n****\nSidebar prose.\n****\n\n____\nQuote prose.\n____\n\n--\nOpen prose.\n--",
                    listOf("Example prose.", "Sidebar prose.", "Quote prose.", "Open prose."),
                ),
                Arguments.of(
                    "a source paragraph under a style is kept",
                    "[source,python]\nprint(\"a. b\")\nprint(2)\n\nProse here.",
                    listOf("Prose here."),
                ),
                Arguments.of(
                    "an indented literal paragraph is kept",
                    "Before.\n\n  literal. text\n  more\n\nAfter.",
                    listOf("Before.", "After."),
                ),
                Arguments.of(
                    "an admonition keeps the label",
                    "NOTE: Careful here.\nTIP: Try this.",
                    listOf("Careful here.", "Try this."),
                ),
                Arguments.of(
                    "an admonition paragraph wraps",
                    "WARNING: Careful\nhere now.",
                    listOf("Careful here now."),
                ),
                Arguments.of(
                    "list markers stay, items translate",
                    "* One\n** Two\n***** Five\n- Dash\n. Ordered\n... Third\n1. Numbered\n* [ ] Open\n* [x] Done\n<1> Callout",
                    listOf("One", "Two", "Five", "Dash", "Ordered", "Third", "Numbered", "Open", "Done", "Callout"),
                ),
                Arguments.of(
                    "a list item wraps over lines and a continuation is kept",
                    "* Item that\n  wraps here\n+\n--\nopen prose.\n--\n* Second",
                    listOf("Item that wraps here", "open prose.", "Second"),
                ),
                Arguments.of(
                    "a description list translates term and description apart",
                    "Term here:: The meaning.\nOther term::\n  Wrapped meaning\n  of it.\nDeep::: Deeper",
                    listOf("Term here", "The meaning.", "Other term", "Wrapped meaning of it.", "Deep", "Deeper"),
                ),
                Arguments.of(
                    "block macros are kept",
                    "image::a.png[Alt text, 100]\ninclude::part.adoc[leveloffset=+1]\nvideo::v.mp4[]\ntoc::[]\nProse.",
                    listOf("Prose."),
                ),
                Arguments.of(
                    "conditionals are kept",
                    "ifdef::env[]\nifndef::env[]\nifeval::[{x} > 1]\nendif::[]\nProse.",
                    listOf("Prose."),
                ),
                Arguments.of("breaks are kept", "Before.\n<<<\n'''\n'''''\nAfter.", listOf("Before.", "After.")),
                Arguments.of(
                    "a table keeps delimiters and specs and translates the cells",
                    "|===\n|One |Two\n\n2+|Wide\n.2+^|Tall |Short\na|List\n|===\nAfter.",
                    listOf("One", "Two", "Wide", "Tall", "Short", "List", "After."),
                ),
                Arguments.of("a CSV table is kept whole", ",===\na, b. c\n,===\nAfter.", listOf("After.")),
                Arguments.of("an escaped pipe stays in the cell", "|===\n|a \\| b |c\n|===", listOf("a \\| b", "c")),
                Arguments.of("a pipe outside a table is text", "Use a | b here.", listOf("Use a | b here.")),
                Arguments.of(
                    "an unclosed listing keeps the rest",
                    "Before.\n----\ncode. here\nmore.",
                    listOf("Before."),
                ),
                Arguments.of("CRLF lines are read", "== Title\r\nProse here.\r\n", listOf("Title", "Prose here.")),
                Arguments.of(
                    "another block ends a wrapped paragraph",
                    "Intro line\n== Heading\nMore text\n* item\nAfter",
                    listOf("Intro line", "Heading", "More text", "item After"),
                ),
            )
    }
}
