package dev.sluide.editors.asciidoc.engine

import dev.sluide.editors.intelligence.SourceSeverity
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.assertEquals

class AsciidocProblemsTest {
    @TempDir
    lateinit var root: Path

    private fun convert(text: String) = engine.convert(text, root.resolve("main.adoc"), root)

    @Test
    fun `Asciidoctor's warnings become problems on their lines`() {
        val text =
            """
            = Problems

            == Section

            ==== Skipped level

            [[dup]]
            First.

            [[dup]]
            Second.

            Uses {does-not-exist} here.

            See xref:no-such-id[] and <<also-missing>>.
            """.trimIndent()

        val result = convert(text)

        assertEquals(
            listOf(
                AsciidocProblem(
                    4,
                    SourceSeverity.WARNING,
                    "section title out of sequence: expected level 2, got level 3",
                ),
                AsciidocProblem(10, SourceSeverity.WARNING, "id assigned to block already in use: dup"),
                AsciidocProblem(12, SourceSeverity.WARNING, "skipping reference to missing attribute: does-not-exist"),
                AsciidocProblem(14, SourceSeverity.WARNING, "possible invalid reference: no-such-id"),
                AsciidocProblem(14, SourceSeverity.WARNING, "possible invalid reference: also-missing"),
            ),
            result.problems,
        )
    }

    @Test
    fun `a problem inside an include sits on the include line`() {
        root.resolve("bad.adoc").writeText("[[dup]]\nIncluded.\n\n== Out\n\n==== Of sequence\n")
        // Asciidoctor logs these two without a line: their text is found in the included file.
        root.resolve("diag.adoc").writeText("Uses {missing-inc}. See <<nowhere-inc>>.\n")
        val text = "= Doc\n\n[[dup]]\nMain.\n\ninclude::bad.adoc[]\n\ninclude::diag.adoc[]\n"

        val result = convert(text)

        assertEquals(
            listOf(
                AsciidocProblem(5, SourceSeverity.WARNING, "id assigned to block already in use: dup"),
                AsciidocProblem(
                    5,
                    SourceSeverity.WARNING,
                    "section title out of sequence: expected level 2, got level 3",
                ),
                AsciidocProblem(
                    7,
                    SourceSeverity.WARNING,
                    "skipping reference to missing attribute: missing-inc",
                ),
                AsciidocProblem(7, SourceSeverity.WARNING, "possible invalid reference: nowhere-inc"),
            ),
            result.problems,
        )
    }

    @Test
    fun `a problem logged twice for one line is reported once`() {
        val result = convert("Uses {missing} and {missing} again.\n")

        assertEquals(
            listOf(AsciidocProblem(0, SourceSeverity.WARNING, "skipping reference to missing attribute: missing")),
            result.problems,
        )
    }

    @Test
    fun `the same problem on two lines is reported on each`() {
        val result = convert("include::gone.adoc[]\n\ninclude::gone.adoc[]\n")

        assertEquals(
            listOf(
                AsciidocProblem(0, SourceSeverity.ERROR, "Include not found: gone.adoc"),
                AsciidocProblem(2, SourceSeverity.ERROR, "Include not found: gone.adoc"),
            ),
            result.problems,
        )
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = ["'{missing} first'|0", "'Text\n{missing} at the start'|1"])
    fun `a reference at the start of a line is found on that line`(
        text: String,
        line: Int,
    ) {
        val result = convert(text)

        assertEquals(
            listOf(AsciidocProblem(line, SourceSeverity.WARNING, "skipping reference to missing attribute: missing")),
            result.problems,
        )
    }

    @Test
    fun `a warning without a line is searched for nowhere`() {
        // The comment holds the text a reference search would look for.
        val result = convert("A footnote:x[].\n\n// xref:invalid footnote reference: x[\n")

        assertEquals(
            listOf(AsciidocProblem(null, SourceSeverity.WARNING, "invalid footnote reference: x")),
            result.problems,
        )
    }

    @Test
    fun `an optional include of a missing attribute is no problem`() {
        // Asciidoctor logs two INFO records for it: the dropped line and the dropped include.
        assertEquals(emptyList(), convert("include::{nope}[opts=optional]\n\nText.\n").problems)
    }

    @Test
    fun `debug records are no problems`() {
        // Asciidoctor logs the unknown style at DEBUG.
        assertEquals(emptyList(), convert("[unknownstyle]\nA paragraph.\n").problems)
    }

    @Test
    fun `a reference whose text is not found has no line`() {
        val result = convert(":target: nowhere\n\nSee <<{target}>>.\n")

        assertEquals(
            listOf(AsciidocProblem(null, SourceSeverity.WARNING, "possible invalid reference: nowhere")),
            result.problems,
        )
    }

    @Test
    fun `anchors map every id of the catalog to its line`() {
        root.resolve("part.adoc").writeText("== From Include\n\n[[inc-inline-host]]\nText with [[inc-inline]]inline.\n")
        val text =
            """
            = Anchors

            == Section Title

            [[block-id]]
            A block.

            [#shorthand]
            Another block.

            Text with [[inline-one]]an anchor and anchor:inline-two[] too.

            == Section Title

            include::part.adoc[]

            Text with [[spaced ]]a blank before the brackets.
            """.trimIndent()

        val result = convert(text)

        assertEquals(
            mapOf(
                "_section_title" to 2,
                // A block's id sits on the block's first line, below its anchor line.
                "block-id" to 5,
                "shorthand" to 8,
                "inline-one" to 10,
                "inline-two" to 10,
                "_section_title_2" to 12,
                "_from_include" to 14,
                "inc-inline-host" to 14,
                "inc-inline" to 14,
                "spaced" to 16,
            ),
            result.anchors,
        )
    }

    companion object {
        private lateinit var engine: AsciidocEngine

        @BeforeAll
        @JvmStatic
        fun start() {
            engine = startedEngine()
        }

        @AfterAll
        @JvmStatic
        fun close() = engine.close()
    }
}
