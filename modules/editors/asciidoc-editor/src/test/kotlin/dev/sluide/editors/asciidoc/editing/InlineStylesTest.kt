package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.asciidoc.highlight.adoc
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.markupediting.applied
import dev.sluide.editors.markupediting.checkChange
import dev.sluide.editors.markupediting.parseMarked
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertTrue

internal class InlineStylesTest {
    private fun toggled(
        style: InlineStyle,
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> toggleInline(text, selection, style) }

    @ParameterizedTest(name = "{0}: {1} -> {2}")
    @MethodSource("cases")
    fun `a mark is constrained between non-word characters and doubled next to a word character`(
        style: InlineStyle,
        input: String,
        expected: String,
    ) = toggled(style, input, expected)

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("writtenForms")
    fun `what the action writes is styled by the highlighter as that mark`(
        style: InlineStyle,
        input: String,
    ) {
        val (text, selection) = parseMarked(input)
        val written = applied(text, toggleInline(text, selection, style)).filter { it !in "⟨⟩‸" }
        val highlighted = adoc(written)
        when (style) {
            InlineStyle.BOLD -> {
                assertTrue(TokenStyle.KEYWORD in highlighted.stylesOf("word"), written)
            }

            InlineStyle.ITALIC -> {
                assertTrue(TokenStyle.TYPE in highlighted.stylesOf("word"), written)
            }

            InlineStyle.MONOSPACE -> {
                assertTrue(TokenStyle.STRING in highlighted.stylesOf("word"), written)
            }

            InlineStyle.STRIKETHROUGH -> {
                assertTrue(TokenStyle.ANNOTATION in highlighted.stylesOf("[.line-through]"), written)
            }
        }
    }

    companion object {
        private fun row(
            style: InlineStyle,
            input: String,
            expected: String,
        ) = Arguments.of(style, input, expected)

        @JvmStatic
        fun cases(): Stream<Arguments> {
            val bold = InlineStyle.BOLD
            val italic = InlineStyle.ITALIC
            val mono = InlineStyle.MONOSPACE
            val strike = InlineStyle.STRIKETHROUGH
            return Stream.of(
                // Constrained: bounded by non-word characters or the line's ends.
                row(bold, "a ⟨w⟩ b", "a *⟨w⟩* b"),
                row(bold, "⟨w⟩", "*⟨w⟩*"),
                row(bold, "(⟨b⟩)", "(*⟨b⟩*)"),
                row(bold, "⟨b⟩.", "*⟨b⟩*."),
                // Unconstrained: a word character touches either side, or the mark could not open after it.
                row(bold, "a⟨b⟩c", "a**⟨b⟩**c"),
                row(bold, "a⟨b⟩ c", "a**⟨b⟩** c"),
                row(bold, "a ⟨b⟩c", "a **⟨b⟩**c"),
                row(bold, "1⟨b⟩", "1**⟨b⟩**"),
                row(bold, ":⟨b⟩ c", ":**⟨b⟩** c"),
                row(bold, ";⟨b⟩", ";**⟨b⟩**"),
                row(bold, "}⟨b⟩", "}**⟨b⟩**"),
                row(bold, "_⟨b⟩_", "_**⟨b⟩**_"),
                row(italic, "⟨w⟩", "_⟨w⟩_"),
                row(italic, "a⟨b⟩c", "a__⟨b⟩__c"),
                row(italic, "*⟨w⟩*", "*_⟨w⟩_*"),
                row(mono, "⟨w⟩", "`⟨w⟩`"),
                row(mono, "a⟨b⟩c", "a``⟨b⟩``c"),
                row(strike, "⟨w⟩", "[.line-through]#⟨w⟩#"),
                row(strike, "a⟨b⟩c", "a[.line-through]##⟨b⟩##c"),
                row(strike, ":⟨b⟩", ":[.line-through]##⟨b⟩##"),
                // Toggle off, the marks outside or inside the selection, single or doubled.
                row(bold, "a *⟨w⟩* b", "a ⟨w⟩ b"),
                row(bold, "a ⟨*w*⟩ b", "a ⟨w⟩ b"),
                row(bold, "a**⟨b⟩**c", "a⟨b⟩c"),
                row(bold, "a⟨**b**⟩c", "a⟨b⟩c"),
                row(italic, "_⟨w⟩_", "⟨w⟩"),
                row(italic, "a__⟨b⟩__c", "a⟨b⟩c"),
                row(italic, "**⟨w⟩**", "**_⟨w⟩_**"),
                row(mono, "`⟨w⟩`", "⟨w⟩"),
                row(mono, "a``⟨b⟩``c", "a⟨b⟩c"),
                row(strike, "[.line-through]#⟨w⟩#", "⟨w⟩"),
                row(strike, "⟨[.line-through]#w#⟩", "⟨w⟩"),
                row(strike, "a[.line-through]##⟨b⟩##c", "a⟨b⟩c"),
                row(strike, "a⟨[.line-through]##b##⟩c", "a⟨b⟩c"),
                // Whitespace at the selection's ends stays outside the marks.
                row(bold, "⟨ w ⟩", " *⟨w⟩* "),
                row(bold, "a ⟨ ⟩", "a  *‸*"),
                // A caret acts on the word at the caret.
                row(bold, "a w‸x b", "a *w‸x* b"),
                row(bold, "w‸ b", "*w‸* b"),
                row(bold, "‸w b", "*‸w* b"),
                row(bold, "a‸b", "*a‸b*"),
                row(bold, "*w‸x*", "w‸x"),
                row(bold, "**w‸x**", "w‸x"),
                row(italic, "w‸x", "_w‸x_"),
                row(mono, "w‸x", "`w‸x`"),
                row(strike, "w‸x", "[.line-through]#w‸x#"),
                row(strike, "[.line-through]#w‸x#", "w‸x"),
                // The word at the caret holds apostrophes, underscores and letters outside the BMP, minus the ends'.
                row(bold, "a don‸'t b", "a *don‸'t* b"),
                row(bold, "a sn‸ake_case b", "a *sn‸ake_case* b"),
                row(bold, "a ‸'q' b", "a ‸'*q*' b"),
                row(bold, "a 'q'‸ b", "a '*q*'‸ b"),
                row(bold, "a _q_‸ b", "a _**q**_‸ b"),
                row(bold, "a 𝐱‸𝐲 b", "a *𝐱‸𝐲* b"),
                row(bold, "a 𝐱𝐲‸ b", "a *𝐱𝐲‸* b"),
                row(bold, "a ‸𝐱𝐲 b", "a *‸𝐱𝐲* b"),
                // Marks at only one end of the selection are no unwrap, nor are the marks of an empty selection's pair.
                row(bold, "⟨a b*⟩", "*⟨a b*⟩*"),
                row(bold, "⟨*a b⟩", "*⟨*a b⟩*"),
                row(bold, "a ⟨**⟩ b", "a *⟨**⟩* b"),
                // A single mark is marked only where Asciidoctor reads it: not after a word character, nor before one.
                row(italic, "my_⟨var⟩_name", "my___⟨var⟩___name"),
                row(italic, "my⟨_var_⟩name", "my__⟨_var_⟩__name"),
                row(bold, "a*⟨b⟩*c", "a**⟨b⟩**c"),
                row(bold, "a⟨*b*⟩c", "a**⟨*b*⟩**c"),
                row(italic, "_⟨b⟩_c", "___⟨b⟩___c"),
                row(bold, "*⟨a⟩  b", "**⟨a⟩*  b"),
                row(bold, "a ⟨w⟩* b", "a *⟨w⟩** b"),
                row(italic, "my_⟨var⟩_ x", "my___⟨var⟩___ x"),
                row(italic, "x _⟨var⟩_y", "x ___⟨var⟩___y"),
                row(italic, "my⟨_var_⟩ x", "my__⟨_var_⟩__ x"),
                row(italic, "x ⟨_var_⟩y", "x __⟨_var_⟩__y"),
                // Each mark has its own characters it cannot open after or close before.
                row(bold, "the \"⟨foo⟩\" key", "the \"*⟨foo⟩*\" key"),
                row(mono, "the \"⟨foo⟩\" key", "the \"``⟨foo⟩``\" key"),
                row(mono, "⟨it⟩'s", "``⟨it⟩``'s"),
                row(mono, "'⟨a⟩'", "'``⟨a⟩``'"),
                row(mono, "x ⟨`it`⟩'s", "x ``⟨`it`⟩``'s"),
                row(strike, "a&⟨b⟩", "a&[.line-through]##⟨b⟩##"),
                row(bold, "a&⟨b⟩", "a&*⟨b⟩*"),
                row(italic, "a'⟨b⟩'", "a'_⟨b⟩_'"),
                // The mark's own characters around an empty pair.
                row(bold, "a '‸' b", "a '*‸*' b"),
                row(bold, "a _‸_ b", "a _**‸**_ b"),
                row(bold, "⟨* [X] a⟩", "* *⟨[X] a⟩*"),
                // Block delimiters and verbatim lines get no marks.
                row(bold, "⟨----\ncode\n----⟩", "⟨----\ncode\n----⟩"),
                row(bold, "⟨a\n----\ncode\n----\nb⟩", "*⟨a*\n----\ncode\n----\n*b⟩*"),
                row(bold, "====\n⟨a\n====⟩", "====\n*⟨a⟩*\n===="),
                row(bold, "⟨....\nx\n....\ny⟩", "....\nx\n....\n*⟨y⟩*"),
                row(bold, "----\nco‸de\n----", "----\nco‸de\n----"),
                row(bold, "----‸\ncode\n----", "----‸\ncode\n----"),
                row(bold, "====\nw‸x\n====", "====\n*w‸x*\n===="),
                row(bold, "a\n\n**‸**\ntext\n****", "a\n\n**‸**\ntext\n****"),
                row(bold, "----\nls *f‸oo*\n----", "----\nls *f‸oo*\n----"),
                // A backtick fence of exactly three backticks and an info string is verbatim, four are not a fence.
                row(bold, "```yaml\nco‸de\n```", "```yaml\nco‸de\n```"),
                row(bold, "⟨a\n```\ncode\n```\nb⟩", "*⟨a*\n```\ncode\n```\n*b⟩*"),
                row(bold, "````\nco‸de\n````", "````\n*co‸de*\n````"),
                // No word: an empty pair, with the caret between; a caret in an empty pair removes it.
                row(bold, "‸", "*‸*"),
                row(bold, "a ‸ b", "a *‸* b"),
                row(bold, "*‸*", "‸"),
                // Alone on a line `****` is a sidebar delimiter (the action writes `*‸*` there): no change.
                row(bold, "**‸**", "**‸**"),
                // Several lines: per line, no blank line inside a mark, no section marker or list marker.
                row(bold, "⟨a\n\nb⟩", "*⟨a*\n\n*b⟩*"),
                row(bold, "⟨== Title\ntext⟩", "== *⟨Title*\n*text⟩*"),
                row(bold, "⟨# Title\ntext⟩", "# *⟨Title*\n*text⟩*"),
                row(bold, "⟨* a\n* b⟩", "* *⟨a*\n* *b⟩*"),
                row(bold, "⟨. a\n1. [x] b⟩", ". *⟨a*\n1. [x] *b⟩*"),
                row(bold, "⟨*a*\nb⟩", "⟨*a*\n*b⟩*"),
                row(bold, "⟨*a*\n*b*⟩", "⟨a\nb⟩"),
                row(bold, "*⟨a\nb⟩*", "⟨a\nb⟩"),
                row(bold, "**⟨*a*\nb⟩**", "**⟨*a*\n*b⟩***"),
                row(bold, "⟨a\nb⟩c", "*⟨a*\n**b⟩**c"),
                row(bold, "== T⟨i⟩tle", "== T**⟨i⟩**tle"),
                row(bold, "a⟨ b⟩", "a *⟨b⟩*"),
                row(bold, "⟨a ⟩b", "*⟨a⟩* b"),
                row(bold, "⟨ a \n b ⟩", " *⟨a* \n *b⟩* "),
            )
        }

        @JvmStatic
        fun writtenForms(): Stream<Arguments> {
            val contexts =
                listOf(
                    "x ⟨word⟩ y",
                    "⟨word⟩",
                    "x⟨word⟩y",
                    "x ⟨word⟩y",
                    "x⟨word⟩ y",
                    ":⟨word⟩",
                    ";⟨word⟩.",
                    "}⟨word⟩",
                    "(⟨word⟩)",
                    "1⟨word⟩2",
                    "⟨word⟩,",
                    "the \"⟨word⟩\" key",
                    "⟨word⟩'s",
                    "'⟨word⟩'",
                    "a&⟨word⟩",
                    "a&⟨word⟩ b",
                    "x ⟨word⟩\"",
                )
            return InlineStyle.entries
                .flatMap { style -> contexts.map { Arguments.of(style, it) } }
                .stream()
        }
    }
}
