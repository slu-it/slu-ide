package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.preview.Heading
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AsciidocOutlineTest {
    private fun headings(vararg lines: String) = AsciidocOutline.headings(lines.joinToString("\n"))

    @Test
    fun `section titles of every level, with the document title as level 1`() {
        assertEquals(
            listOf(
                Heading(1, "Doc", 0),
                Heading(2, "Two", 2),
                Heading(3, "Three", 4),
                Heading(4, "Four", 5),
                Heading(5, "Five", 6),
                Heading(6, "Six", 7),
            ),
            headings("= Doc", "", "== Two", "", "=== Three", "==== Four", "===== Five", "====== Six"),
        )
    }

    @Test
    fun `Markdown-style titles count as Asciidoctor reads them`() {
        assertEquals(
            listOf(Heading(1, "One", 0), Heading(2, "Two", 1), Heading(6, "Six", 2)),
            headings("# One", "## Two", "###### Six"),
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "==Two", "======= Seven", "####### Seven", "== ", "== ** **", "=",
            "text == not", "A paragraph.", "* An item",
        ],
    )
    fun `markers without a blank after them, seven of them or no text are no title`(line: String) {
        assertEquals(emptyList(), headings(line))
    }

    @Test
    fun `a title is plain text without its inline marks and a closing run of markers`() {
        assertEquals(
            listOf(
                Heading(2, "Bold it mono marked", 0),
                Heading(3, "The {product} guide", 1),
                Heading(2, "C# and snake_case names", 2),
                Heading(2, "unconstrained bold", 3),
            ),
            headings(
                "==  *Bold* _it_ `mono` #marked# ==",
                "=== The {product} guide\t",
                "== C# and snake_case names",
                "== **un**constrained __bold__",
            ),
        )
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "*a*|a", "_a_|a", "`a`|a", "#a#|a", "x *a* y|x a y", "*a*.|a.", "*a b*|a b",
            "x*a*|x*a*", ";*a*|;*a*", ":*a*|:*a*", "}*a*|}*a*", ".*a*|.a",
            "* a*|* a*", "*a *|*a *", "*a*b|*a*b", "*a*b c*|a*b c", "*a_|*a_", "*a*_|*a*_", "**|**", "x *|x *",
        ],
    )
    fun `a constrained pair is marks at word boundaries around text without blanks at its ends`(
        title: String,
        text: String,
    ) {
        assertEquals(listOf(Heading(2, text, 0)), headings("== $title"))
    }

    @Test
    fun `a closing run is the opening markers after a blank`() {
        assertEquals(
            listOf(
                Heading(2, "x=", 0),
                Heading(2, "y ===", 1),
                Heading(2, "a = b", 2),
                Heading(2, "z", 3),
                Heading(2, "==", 4),
            ),
            headings("== x=", "== y ===", "== a = b ==", "## z ##", "== =="),
        )
    }

    /** A title line of 64 KiB full of unclosed marks: stripping them must not scan the rest of the line per mark. */
    @Test
    fun `a long title line with many marks is read fast`() {
        val line = "== " + "*a ".repeat((1 shl 16) / 3)
        headings(line)

        val start = threads.currentThreadCpuTime
        val found = headings(line)
        val nanos = threads.currentThreadCpuTime - start

        assertEquals(1, found.size)
        assertTrue(nanos < 500_000_000L, "64 KiB took ${nanos / 1_000_000} ms")
    }

    @Test
    fun `underlined titles count as Asciidoctor reads them`() {
        assertEquals(
            listOf(Heading(1, "Document Title", 0), Heading(2, "Section One", 5), Heading(2, "Atx Two", 10)),
            AsciidocOutline.headings(
                "Document Title\n==============\n\nIntro.\n\nSection One\n-----------\n\nText.\n\n== Atx Two\n\nMore.\n",
            ),
        )
    }

    @ParameterizedTest
    @CsvSource("=====,1", "------,2", "~~~~~,3", "^^^^^,4", "++++,5")
    fun `an underline gives the level and may be one longer or shorter than the title`(
        underline: String,
        level: Int,
    ) {
        assertEquals(listOf(Heading(level, "Title", 0)), headings("Title", underline))
    }

    @ParameterizedTest
    @CsvSource(
        "Title,---",
        ".Title,------",
        ". x,---",
        "// note,-------",
        "[source],--------",
        "!!!!,----",
        "Title,*****",
        "Title,--=--",
        "Some text,Title",
    )
    fun `an underline needs title text at the start of a block and about its length`(
        first: String,
        second: String,
    ) {
        assertEquals(emptyList(), headings(first, second, "-----"))
    }

    @Test
    fun `a title line inside a paragraph is text`() {
        assertEquals(
            listOf(Heading(2, "After", 3), Heading(2, "Next", 4)),
            headings("Some text", "== Not a title", "", "== After", "== Next"),
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["----", "....", "====", "****", "____", "++++", "////", "--", "|===", ",===", ":===", "!===", "```"],
    )
    fun `titles inside a delimited block are skipped`(delimiter: String) {
        assertEquals(
            listOf(Heading(2, "Before", 0), Heading(2, "After", 5)),
            headings("== Before", delimiter, "== Inside", "# Inside too", delimiter, "== After"),
        )
    }

    @Test
    fun `a fence with a language closes on a bare fence`() {
        assertEquals(
            listOf(Heading(2, "After", 4)),
            headings("```kotlin", "== Inside", "```other", "```", "== After"),
        )
    }

    @Test
    fun `a block closes only on a delimiter of its own length`() {
        assertEquals(
            listOf(Heading(2, "After", 6)),
            headings("-----", "== Inside", "----", "------", "== Still inside", "-----", "== After"),
        )
    }

    @Test
    fun `a block closes only on a delimiter of its own kind`() {
        assertEquals(
            listOf(Heading(2, "After", 6)),
            headings("----", "....", "|===", "--", "== Inside", "----", "== After"),
        )
    }

    /** Asciidoctor reads a block up to the first line equal to its delimiter and does not track nesting. */
    @Test
    fun `a block closes at the first line equal to its delimiter, also one inside a block in it`() {
        assertEquals(
            listOf(Heading(1, "Doc", 0)),
            headings("= Doc", "====", "----", "====", "----", "== Inside", "====", "== Still in the listing"),
        )
        assertEquals(
            listOf(Heading(1, "Doc", 0), Heading(2, "After", 7)),
            headings("= Doc", "", "|===", "|Cell", "-----", "|===", "", "== After"),
        )
        assertEquals(
            listOf(Heading(1, "Doc", 0), Heading(2, "After", 7)),
            headings("= Doc", "", "====", "****", "text", "====", "", "== After"),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["|===x", "x===", "|==", "####", "~~~~", "---", "-- x", "````"])
    fun `lines like delimiters open no block`(line: String) {
        assertEquals(listOf(Heading(2, "After", 2)), headings(line, "", "== After"))
    }

    @Test
    fun `an unclosed block runs to the end`() {
        assertEquals(listOf(Heading(1, "Doc", 0)), headings("= Doc", "....", "== Inside", "== Also inside"))
    }

    @Test
    fun `comment lines are no titles, and three slashes start a paragraph`() {
        assertEquals(
            listOf(Heading(2, "Real", 1)),
            headings("// == Commented", "== Real", "//== Not either", "", "/// text", "== Not a title"),
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "[[intro]]", "[[intro, Intro]]", ".Caption", "..Caption", ":leveloffset: +1", ":toc:", ":!sectnums:",
            ":sectnums!:",
        ],
    )
    fun `block metadata at a block start keeps the title after it`(line: String) {
        assertEquals(listOf(Heading(1, "Doc", 0), Heading(2, "Next", 3)), headings("= Doc", "", line, "== Next"))
    }

    @Test
    fun `attribute entries under the document title keep the title after them`() {
        assertEquals(
            listOf(Heading(1, "Doc", 0), Heading(2, "First", 3)),
            headings("= Doc", ":toc:", ":sectnums:", "== First"),
        )
    }

    @Test
    fun `a block title is no underlined title, but the text after it may be`() {
        assertEquals(
            listOf(Heading(1, "Doc", 0), Heading(2, "Text", 3), Heading(2, "After", 6)),
            headings("= Doc", "", ".Caption", "Text", "----", "", "== After"),
        )
    }

    @Test
    fun `preprocessor directives leave the scanner where it was`() {
        assertEquals(
            listOf(Heading(1, "Doc", 0), Heading(2, "GitHub notes", 3)),
            headings("= Doc", "", "ifdef::env-github[]", "== GitHub notes", "endif::[]"),
        )
        assertEquals(emptyList(), headings("Some text", "ifndef::x[]", "== Not a title"))
        assertEquals(
            listOf(Heading(2, "Title", 0)),
            headings("Title", "ifeval::[{level} > 1]", "-----", "endif::[]"),
        )
    }

    @Test
    fun `discrete headings are listed`() {
        assertEquals(listOf(Heading(3, "Loose", 1)), headings("[discrete]", "=== Loose"))
    }

    @Test
    fun `Windows line breaks are no part of a title or a delimiter`() {
        assertEquals(
            listOf(Heading(2, "One", 0), Heading(2, "Two", 4)),
            AsciidocOutline.headings("== One\r\n----\r\n== Inside\r\n----\r\n== Two\r\n"),
        )
    }

    /**
     * A 1 MiB document, as in IncludeSelectionTest: four times the text takes about four times as long when linear,
     * sixteen times when quadratic. The best of a few runs after a warm-up keeps JIT noise out; the time is this
     * thread's CPU time. A generous cap catches a slow scanner that grows linearly.
     */
    @Test
    fun `a 1 MiB document is scanned in linear time`() {
        val full = document(1 shl 20)
        val quarter = document(1 shl 18)
        AsciidocOutline.headings(quarter)

        val quarterNanos = bestOf(quarter)
        val fullNanos = bestOf(full)

        assertTrue(fullNanos < 5_000_000_000L, "1 MiB took ${fullNanos / 1_000_000} ms")
        val ratio = fullNanos.toDouble() / maxOf(quarterNanos, 1)
        assertTrue(ratio <= 8.0, "4x the text took ${"%.1f".format(ratio)}x the time")
    }

    /** Sections, listings and paragraphs up to [size] characters; an open block at the end that never closes. */
    private fun document(size: Int): String =
        buildString {
            var i = 0
            while (length < size) {
                append("== Section *").append(i).append("*\n\nSome text.\n\n----\n== code\n----\n\n")
                i++
            }
            append("====\n")
        }

    private val threads = ManagementFactory.getThreadMXBean()

    private fun bestOf(text: String): Long =
        (1..3).minOf {
            val start = threads.currentThreadCpuTime
            AsciidocOutline.headings(text)
            threads.currentThreadCpuTime - start
        }

    @ParameterizedTest
    @ValueSource(
        strings = [
            ":stem:", ":stem: latexmath", "Area stem:[x^2]", "latexmath:[\\sqrt{2}]", "asciimath:[a/b]",
            "[stem]", "[latexmath]", "[asciimath,id=sum]",
        ],
    )
    fun `STEM is named as a limitation`(text: String) {
        assertEquals("STEM formulas are shown as source text", stemLimitation("= Doc\n$text\n"))
    }

    @Test
    fun `a text without STEM has no limitation`() {
        assertNull(stemLimitation("= Doc\nThe stem: of a plant, a :stem: inside a line, [stem] in a line.\n[stemma]\n"))
    }
}
