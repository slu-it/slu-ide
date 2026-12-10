package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * However a text is cut off, in whatever line endings, nothing is flagged: the highlighter returns without an error
 * spans that are sorted, do not overlap, are not empty and stay within the text.
 */
class AsciidocWellFormedTest {
    private val document =
        """
        = Title

        :author: Jane Doe
        :desc: first \
          second +
        :!toc:

        NOTE: Some *bold _it_* text {name} link:a.html[x *y*] https://a.b/c. <<id,t>> [[anchor]] +
        [.role]#marked# `code` +pass+ **un**bound __x__ a\*b a**b**c [#id]*q* ++x++

        .Block title
        [source,java]
        ----
        int x;
        ----

        [plantuml]
        ....
        @startuml
        ....

        [NOTE,caption=x]
        ====
        * item [x]
        ** [ ] deep
        . one
        1. two
        a) three
        iv) four
        term:: def *b*
        other;; def
        image::a.png[x] x:: y
        +
        attached
        ====

        ////
        comment
        ////
        // line
        /// not

        |===
        |a |b *c*
        2+|spans a|
        == In cell

        * list
        !===
        !x !y
        !===
        |===
        ,===
        1,2
        ,===

        ```toml
        text
        ```
        '''
        <<<
        ++++
        raw
        ++++
        --
        open
        --
        [source]
        plain paragraph
        [source,java]
          indented source
        .
        """.trimIndent()

    private val languages: (String) -> SyntaxHighlighter? = { language ->
        if (language == "java") SyntaxHighlighter { listOf(HighlightSpan(0, it.length, TokenStyle.NUMBER)) } else null
    }

    private fun assertWellFormed(
        text: String,
        label: String,
    ) {
        val spans = AsciidocHighlighter(languages).highlight(text)
        assertTrue(
            spans.all { it.start in 0 until it.end && it.end <= text.length },
            "$label: within the text and not empty",
        )
        assertTrue(spans.zipWithNext().all { (a, b) -> a.end <= b.start }, "$label: sorted and disjoint")
    }

    @Test
    fun `every prefix of a document with every feature is well formed`() {
        val variants =
            mapOf(
                "LF" to document,
                "CRLF" to document.replace("\n", "\r\n"),
                "blank first" to "\n  \n$document",
                "tabs" to document.replace("\n", "\n\t"),
                "no end" to document.trimEnd(),
            )
        for ((name, text) in variants) {
            for (length in 0..text.length) assertWellFormed(text.substring(0, length), "$name, $length characters")
        }
    }

    @Test
    fun `every suffix of a document with every feature is well formed`() {
        for (from in document.indices) assertWellFormed(document.substring(from), "from $from")
    }

    @Test
    fun `the document is highlighted with spans of many styles`() {
        val styles = Highlighted(document, AsciidocHighlighter(languages)).spans.map { it.style }.toSet()
        assertEquals(TokenStyle.entries.toSet() - TokenStyle.TAG, styles)
    }

    @Test
    fun `an empty text has no spans`() {
        assertEquals(emptyList(), AsciidocHighlighter(languages).highlight(""))
    }
}
