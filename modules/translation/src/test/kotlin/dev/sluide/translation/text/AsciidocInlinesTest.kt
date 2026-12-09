package dev.sluide.translation.text

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals

class AsciidocInlinesTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("inlines")
    fun `inline rules protect spans and keep marks in the sentence`(
        name: String,
        text: String,
        translatable: String,
        spans: List<String>,
    ) {
        val sentence = TranslationText.segments(text, Markup.ASCIIDOC).filterIsInstance<Segment.Sentence>().single()

        assertEquals(translatable, sentence.text, name)
        assertEquals(spans, sentence.spans, name)
        assertRoundTrip(text, Markup.ASCIIDOC)
    }

    @Test
    fun `a link keeps its target and the translated text comes between the brackets`() {
        val text = "Read the link:docs/guide.adoc[user guide] first."
        val segments = TranslationText.segments(text, Markup.ASCIIDOC)

        val result = TranslationText.assemble(text, segments) { "Lies zuerst den [1]Benutzerleitfaden[2]." }

        assertEquals("Lies zuerst den link:docs/guide.adoc[Benutzerleitfaden].", result)
    }

    @Test
    fun `a realistic README round-trips and only prose goes to the model`() {
        val sentences = sentences(README, Markup.ASCIIDOC)

        assertEquals(
            listOf(
                "My Project",
                "A small tool for [1].",
                "It is fast.",
                "Install",
                "Run [1] and open [2].",
                "Install it with the [1]Gradle plugin[2].",
                "Install options",
                "Pick a goal",
                "Careful, it is [1]slow[2].",
                "Usage",
                "Name",
                "Meaning",
                "The input file",
                "Quoted advice: stay calm.",
                "See [1]the docs[2] or write to [3].",
                "Done item",
                "A note.[1]Noted.[2]",
                "License",
                "MIT, see [1]LICENSE[2].",
            ),
            sentences,
        )
        assertRoundTrip(README, Markup.ASCIIDOC)
        assertEquals(false, sentences.any { "println" in it || "ifdef" in it || "image" in it || "TODO" in it })
    }

    companion object {
        private val README =
            """
            = My Project
            Jane Doe <jane@example.org>
            v1.0, 2026-01-01: first
            :toc:
            :source-highlighter: rouge

            // a comment
            ////
            a comment block. with text.
            ////

            A small tool for `scripts`. It is fast.

            == Install

            Run `gradle build` and open http://localhost:8080[].
            Install it with the https://plugins.gradle.org[Gradle plugin].

            [source,kotlin]
            ----
            fun main() = println("not translated. really.")
            ----

            .Install options
            [#opts.big]
            ifdef::env-github[]
            image::logo.png[Logo]
            endif::[]

            === Pick a goal

            [WARNING]
            ====
            Careful, it is link:slow.adoc[slow].
            ====

            == Usage

            |===
            | Name | Meaning

            | `-v` | The input file
            |===

            [quote, Someone]
            ____
            Quoted advice: stay calm.
            ____

            See xref:docs.adoc[the docs] or write to team@example.org.

            '''

            * [x] Done item
            * pass:[<b>raw</b>]

            [[end]]
            A note.footnote:[Noted.]
            <<<

            == License

            MIT, see link:LICENSE[LICENSE].
            """.trimIndent()

        @JvmStatic
        fun inlines() =
            listOf(
                Arguments.of(
                    "xref keeps target, translates text",
                    "See xref:other.adoc#sec[the section] now.",
                    "See [1]the section[2] now.",
                    listOf("xref:other.adoc#sec[", "]"),
                ),
                Arguments.of(
                    "link keeps target, translates text",
                    "See link:a.html[the page] now.",
                    "See [1]the page[2] now.",
                    listOf("link:a.html[", "]"),
                ),
                Arguments.of(
                    "a URL macro keeps target, translates text",
                    "See https://example.org/a?b=c[the site] now.",
                    "See [1]the site[2] now.",
                    listOf("https://example.org/a?b=c[", "]"),
                ),
                Arguments.of(
                    "a macro with attributes is kept whole",
                    "See https://example.org[the site, window=_blank] now.",
                    "See [1] now.",
                    listOf("https://example.org[the site, window=_blank]"),
                ),
                Arguments.of(
                    "a bare URL is kept",
                    "See https://example.org/a now.",
                    "See [1] now.",
                    listOf("https://example.org/a"),
                ),
                Arguments.of(
                    "an empty URL macro is kept whole",
                    "See https://example.org[] now.",
                    "See [1] now.",
                    listOf("https://example.org[]"),
                ),
                Arguments.of(
                    "image macro is kept whole",
                    "A image:a.png[Alt text] here.",
                    "A [1] here.",
                    listOf("image:a.png[Alt text]"),
                ),
                Arguments.of("kbd is kept", "Press kbd:[Ctrl+C] now.", "Press [1] now.", listOf("kbd:[Ctrl+C]")),
                Arguments.of("btn is kept", "Press btn:[Save] now.", "Press [1] now.", listOf("btn:[Save]")),
                Arguments.of(
                    "menu is kept",
                    "Open menu:File[Save As] now.",
                    "Open [1] now.",
                    listOf("menu:File[Save As]"),
                ),
                Arguments.of(
                    "footnote text is translated",
                    "A claim footnote:[The source] holds.",
                    "A claim [1]The source[2] holds.",
                    listOf("footnote:[", "]"),
                ),
                Arguments.of(
                    "attribute references are kept",
                    "Version {version} of {product-name} here.",
                    "Version [1] of [2] here.",
                    listOf("{version}", "{product-name}"),
                ),
                Arguments.of("cross references are kept", "See <<intro>> now.", "See [1] now.", listOf("<<intro>>")),
                Arguments.of(
                    "a cross reference text is translated",
                    "See <<intro,the intro>> now.",
                    "See [1]the intro[2] now.",
                    listOf("<<intro,", ">>"),
                ),
                Arguments.of("an inline anchor is kept", "[[start]]Begin here.", "[1]Begin here.", listOf("[[start]]")),
                Arguments.of(
                    "an anchor macro is kept",
                    "Begin anchor:start[] here.",
                    "Begin [1] here.",
                    listOf("anchor:start[]"),
                ),
                Arguments.of("passthrough +text+ is kept", "Use +a.b+ now.", "Use [1] now.", listOf("+a.b+")),
                Arguments.of("passthrough ++text++ is kept", "Use ++a.b++ now.", "Use [1] now.", listOf("++a.b++")),
                Arguments.of(
                    "pass macro is kept",
                    "Use pass:[<b>x</b>] now.",
                    "Use [1] now.",
                    listOf("pass:[<b>x</b>]"),
                ),
                Arguments.of("monospace is kept", "Use `a.b` now.", "Use [1] now.", listOf("`a.b`")),
                Arguments.of(
                    "double backtick monospace is kept",
                    "Use ``a`b`` now.",
                    "Use [1] now.",
                    listOf("``a`b``"),
                ),
                Arguments.of(
                    "marks stay in the sentence",
                    "A *bold* and _italic_ and #marked# and H~2~O and x^2^ word.",
                    "A *bold* and _italic_ and #marked# and H~2~O and x^2^ word.",
                    emptyList<String>(),
                ),
                Arguments.of(
                    "plus signs in prose are text",
                    "C++ and C++ are a + b + c.",
                    "C++ and C++ are a + b + c.",
                    emptyList<String>(),
                ),
                Arguments.of(
                    "an escaped reference is text",
                    "Write \\{name} here.",
                    "Write \\{name} here.",
                    emptyList<String>(),
                ),
                Arguments.of(
                    "an e-mail address is kept",
                    "Write to a@example.org now.",
                    "Write to [1] now.",
                    listOf("a@example.org"),
                ),
            )
    }
}
