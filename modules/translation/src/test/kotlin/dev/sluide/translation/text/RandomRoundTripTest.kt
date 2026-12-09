package dev.sluide.translation.text

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.random.Random

/**
 * Texts of random fragments that start or end Markdown, AsciiDoc, HTML, URLs and placeholder tokens, in the places where they
 * hurt: every text must still be covered without gaps, and every sentence must come back through the placeholders.
 * The seed is fixed, so a failure repeats; the message holds the text.
 */
class RandomRoundTripTest {
    @ParameterizedTest(name = "markup = {0}")
    @EnumSource(Markup::class)
    fun `random texts round-trip`(markup: Markup) {
        val random = Random(SEED)
        repeat(ROUNDS) {
            val fragments = random.nextInt(1, MAX_FRAGMENTS)
            val text = (1..fragments).joinToString("") { FRAGMENTS[random.nextInt(FRAGMENTS.size)] }
            for (placeholders in listOf(Placeholders.CURLY, Placeholders.UNDERSCORES, Placeholders.SQUARE)) {
                assertRoundTrip(text, markup, placeholders)
            }
        }
    }

    private companion object {
        const val SEED = 20260611L
        const val ROUNDS = 1500
        const val MAX_FRAGMENTS = 40
        val FRAGMENTS =
            listOf(
                " ",
                "[",
                "](",
                "<!--",
                "-->",
                "\n",
                "> ",
                "- ",
                "| ",
                "---",
                "```",
                "[1]",
                "[2]",
                "{1}",
                "__1__",
                "⟦1⟧",
                "http://",
                "@",
                "\r\n",
                "  ",
                "\\",
                "`",
                "text",
                "words",
                "Word.",
                "a.b",
                "#",
                "1. ",
                "~~~",
                "<b>",
                "</b>",
                "|",
                ":",
                "www.",
                "(",
                ")",
                "!",
                "![",
                "[^1]",
                "*",
                "_",
                "\t",
                "    ",
                "x@y.org",
                "<https://a.b>",
                "]: ",
                "===",
                "[[",
                "]]",
                "{",
                "}",
                "{name}",
                "::",
                "|===\n",
                "----\n",
                "....\n",
                "////\n",
                "xref:",
                "link:a[",
                "<<",
                ">>",
                "+",
                "++",
                "pass:[",
                "image::a[",
                "NOTE: ",
                " +\n",
                ":a: b\n",
                "= ",
                ".Title\n",
                "2+|",
                "ifdef::x[]\n",
                "'''",
            )
    }
}
