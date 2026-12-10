package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.markupediting.WordCountResult
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** [AsciidocWordCounter]: which text of an AsciiDoc source counts; what a word is, is `WordRulesTest`'s. */
class AsciidocWordCounterTest {
    private fun words(text: String) = AsciidocWordCounter.words(text)

    @Test
    fun `prose is counted by words across lines`() {
        assertEquals(4, words("Hello brave new world."))
        assertEquals(2, words("one\ntwo"))
        assertEquals(2, words("one\r\ntwo\r\n"))
        assertEquals(0, words(""))
        assertEquals(0, words("  \n\n\t\n"))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "listing,----",
        "literal,....",
        "passthrough,++++",
        "comment,////",
        "long listing delimiter,-------",
    )
    fun `a delimited verbatim block is no words`(
        kind: String,
        delimiter: String,
    ) {
        assertEquals(2, words("keep\n\n$delimiter\ncode words here\n\nmore code\n$delimiter\n\nafter"), kind)
    }

    @Test
    fun `only a closing line equal to the opening one ends a block`() {
        assertEquals(1, words("----\ncode\n-----\nmore code\n--- \n----\nafter"))
    }

    @Test
    fun `a fence and a stem block are no words`() {
        assertEquals(2, words("keep\n\n```kotlin\nval a = 1 two three\n```\n\nafter"))
        assertEquals(1, words("[stem]\n++++\nx^2 + y\n++++\nafter"))
        assertEquals(1, words("[latexmath]\n++++\nsum of things\n++++\n\nafter"))
    }

    @Test
    fun `a source, listing or stem paragraph after its attribute line is no words`() {
        assertEquals(1, words("[source]\n--\ncode words here\n--\nafter"))
    }

    @Test
    fun `an indented literal paragraph is no words but an indented list item is`() {
        assertEquals(2, words("keep\n\n  indented literal text\n  more literal\n\nmore"))
        assertEquals(2, words("  * nested item"))
        assertEquals(1, words("* first\n\n  continued item text"), "a literal paragraph after a blank")
    }

    @Test
    fun `an unclosed block runs to the end of the text`() {
        assertEquals(1, words("keep\n\n----\ncode\nmore code"))
        assertEquals(1, words("keep\n////\ncomment\nmore comment"))
        assertEquals(1, words("keep\n\n----\n|cell\n"))
        assertEquals(1, words("keep\n\n```\ncode here"))
    }

    @Test
    fun `comment lines, attribute entries and attribute lines are no words`() {
        assertEquals(2, words("one\n// skipped words\ntwo"))
        assertEquals(1, words(":name: value here\nkeep"))
        assertEquals(1, words(":desc: first \\\nsecond line\n\nkeep"))
        assertEquals(1, words(":!flag:\n:name!:\nkeep"))
        assertEquals(2, words("[quote, Someone Else]\nbody text"))
        assertEquals(1, words("[#intro.role%opt]\ntext"))
        assertEquals(2, words("one\n[[anchor-id]]\ntwo"))
    }

    @Test
    fun `a line that looks like a comment but has three slashes is text`() {
        assertEquals(2, words("/// not comment"))
    }

    @Test
    fun `preprocessor directives count nothing, the content between them does`() {
        assertEquals(2, words("ifdef::env-github[]\nvisible text\nendif::[]"))
        assertEquals(1, words("include::chapter.adoc[]\nword"))
        assertEquals(1, words("ifndef::env-github[:icons: font]\nword"))
    }

    @Test
    fun `an image counts its alt text, other block macros nothing`() {
        assertEquals(0, words("image::pic.png[]"))
        assertEquals(0, words("video::abc123[youtube]"))
        assertEquals(0, words("toc::[]"))
        assertEquals(2, words("one\n\nimage::{base}/pic.png[Alt]"))
    }

    @Test
    fun `table delimiters and cell specs are no words, cell text is`() {
        assertEquals(5, words("|===\n|cell one |cell two\n|three\n|===\n"))
        assertEquals(2, words("|===\n2+|spanned text\n|===\n"))
        assertEquals(2, words("|===\n.2+^.^a|tall cell\n|===\n"))
        assertEquals(1, words("[cols=\"1,2\"]\n|===\n|dev|\n|===\n"))
        assertEquals(3, words("|===\n|a\\|b |c\n|===\n"))
        assertEquals(2, words("|===\n// comment\n|one |two\n|===\n"))
        assertEquals(2, words("|===\n|one\n|===\nafter\n"))
    }

    @Test
    fun `list markers and checkboxes are no words`() {
        assertEquals(7, words("* one\n** two\n. three\n1. four\nb. five\n- six\n* [x] seven"))
        assertEquals(2, words("iv) item\n* [ ] todo"))
        assertEquals(3, words("term:: definition here"))
        assertEquals(2, words("term;; text\n"))
    }

    @Test
    fun `section markers, titles and block titles count their text`() {
        assertEquals(3, words("== Section title\n\ntext"))
        assertEquals(2, words("### Deep title"))
        assertEquals(3, words("Title text\n----------\nbody"))
        assertEquals(3, words(".A title\ntext"))
        assertEquals(1, words("= Doc\n:author: Someone Else\n:revnumber: 1"))
    }

    @Test
    fun `admonition labels, breaks and delimiter lines are no words`() {
        assertEquals(2, words("[NOTE]\ntake care"))
        assertEquals(2, words("====\nexample text\n====\n"))
        assertEquals(1, words("--\nopen\n--"))
        assertEquals(0, words("'''\n<<<\n"))
        assertEquals(2, words("<1> callout text"))
        assertEquals(2, words("* item\n+\ntext"))
    }

    @Test
    fun `anchors and attribute references are no words`() {
        assertEquals(2, words("text [[anchor-id]]more"))
        assertEquals(2, words("text [#x.role]#here#"))
        assertEquals(1, words("{name} plain"))
        assertEquals(2, words("a{name}b"))
        assertEquals(5, words("a {not a name} b"))
        assertEquals(3, words("a \\{x} b"))
    }

    @Test
    fun `URLs and the targets of link macros are no words, the labels are`() {
        assertEquals(2, words("see https://example.com/a/b now"))
        assertEquals(2, words("https://example.com/a[Example site]"))
        assertEquals(2, words("link:docs/a.adoc[the docs]"))
        assertEquals(2, words("xref:other.adoc#x[label here]"))
        assertEquals(1, words("mailto:me@example.com[Me]"))
        assertEquals(2, words("a ftp://host/file b"))
        assertEquals(1, words("<https://example.com/x> done"))
        assertEquals(3, words("Note: see more"))
    }

    @Test
    fun `an xref counts its label, not its id`() {
        assertEquals(3, words("<<id,Label text>> end"))
        assertEquals(1, words("<<id>> end"))
        assertEquals(3, words("<< open text here"))
    }

    @Test
    fun `inline marks are removed so that a marked word stays one`() {
        assertEquals(1, words("**bold**ing"))
        assertEquals(5, words("a *b* _c_ `d` #e#"))
        assertEquals(1, words("x^2^"))
        assertEquals(4, words("link text with another"))
    }

    @Test
    fun `a selection counts as a fragment of its own`() {
        val text = "alpha\n\n----\nthree words here\n----\n\nomega"
        val at = text.indexOf("three")
        val selection = IndexRange(at, at + "three words here".length)

        assertEquals(WordCountResult(2, 3), AsciidocWordCounter.count(text, selection))
        assertEquals(WordCountResult(2, null), AsciidocWordCounter.count(text, IndexRange(3, 3)))
        assertEquals(1, AsciidocWordCounter.selectedWords("one two", IndexRange(4, 99)), "the end is clamped")
        assertEquals(1, AsciidocWordCounter.selectedWords("one two", IndexRange(-5, 3)), "the start is clamped")
        assertEquals(0, AsciidocWordCounter.selectedWords("one two", IndexRange(3, 4)), "a space holds no word")
    }

    @Test
    fun `a part of the Asciidoctor README counts its prose`() {
        val excerpt =
            """
            = Asciidoctor
            :idprefix:
            // settings:
            ifndef::env-github[:icons: font]
            :url-ruby: https://www.ruby-lang.org

            == Requirements

            Asciidoctor works on Linux, macOS and Windows and requires one of the following implementations of {url-ruby}[Ruby]:

            * CRuby (aka MRI)
            * TruffleRuby (GraalVM)

            [CAUTION]
            ====
             RUBYOPT="-E utf-8:utf-8"

            Once you make this change, all your Unicode headaches should be behind you.
            ====
            """.trimIndent()

        // title 1, heading 1, sentence 16, list 3 + 2, the caution's sentence 13
        assertEquals(1 + 1 + 16 + 5 + 13, words(excerpt))
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `mixed constructs and hostile runs are counted in linear time`() {
        val block =
            """
            = Title
            :a: b
            // c
            [source,java]
            ----
            code
            ----
            |===
            |a |b
            |===
            * item *bold* link:x[y] <<id,l>> {ref} https://e.org[t]
            ifdef::x[]
            NOTE: text [[a]] [#b]#c#

            """.trimIndent() + "\n"
        val inputs =
            mapOf(
                "mixed" to block.repeat((2 shl 20) / block.length),
                "stars" to "*".repeat(1 shl 20),
                "mixed marks" to "*_`#+^~".repeat(1 shl 17),
                "pairs" to "**a ".repeat(1 shl 18),
                "scripts" to "^a".repeat(1 shl 19),
                "open marks" to "*a _b ".repeat(1 shl 17),
                "brackets" to "[".repeat(1 shl 20),
                "braces" to "{".repeat(1 shl 20),
                "anchors" to "[#".repeat(1 shl 19),
                "xrefs" to "<<".repeat(1 shl 19),
                "unclosed comment" to "////\n" + "word\n".repeat(1 shl 18),
                "unclosed comments" to "////\n".repeat(1 shl 18),
                "pipes" to "|===\n" + "|".repeat(1 shl 20),
                "no pipes" to "|===\n" + "a\n".repeat(1 shl 19),
                "macros" to "link:".repeat(1 shl 18),
                "open anchors" to "[[a ".repeat(1 shl 18),
                "nested blocks" to "====\n****\n".repeat(1 shl 18),
                "pairs across lines" to "\"a**b\n".repeat(1 shl 18),
                "open roles" to "[.a ".repeat(1 shl 18),
            )
        val counter =
            SyntaxHighlighter {
                AsciidocWordCounter.words(it)
                emptyList()
            }
        for ((name, text) in inputs) assertFast(name, counter, text)
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `many macros without a closing bracket are counted in linear time`() {
        val counter =
            SyntaxHighlighter {
                AsciidocWordCounter.words(it)
                emptyList()
            }
        assertFast("open macros", counter, "link:x[".repeat(30_000), limit = 1.seconds)
        assertFast("open URLs", counter, "https://a[".repeat(30_000), limit = 1.seconds)
        assertFast("open label macros", counter, "link:x[a link:x[".repeat(15_000), limit = 1.seconds)
    }
}
