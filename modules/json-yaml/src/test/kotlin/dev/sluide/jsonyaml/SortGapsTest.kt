package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** Which comments of a gap between two members trail the first and which lead the second. */
class SortGapsTest {
    private fun tokens(gap: String): GapTokens {
        val tokens = GapTokens()
        val scanner = JsonScanner(gap, gap.length, 0)
        while (true) {
            scanner.next()
            when (scanner.kind) {
                JsonTokenKind.COMMA -> tokens.add(scanner.start, scanner.end, GapTokens.COMMA)
                JsonTokenKind.LINE_COMMENT -> tokens.add(scanner.start, scanner.end, GapTokens.LINE)
                JsonTokenKind.BLOCK_COMMENT -> tokens.add(scanner.start, scanner.end, GapTokens.BLOCK)
                else -> return tokens
            }
        }
    }

    private fun resolve(
        gap: String,
        prevEnd: Int,
        hasPrev: Boolean,
        hasNext: Boolean,
        afterOpen: Int,
    ): GapResolution {
        val out = GapResolution()
        SortGaps.resolve(gap, tokens(gap), prevEnd, gap.length, afterOpen, hasPrev, hasNext, out)
        return out
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("gaps")
    fun `splits a gap into what trails and what leads`(
        name: String,
        gap: String,
        hasNext: Boolean,
        trailing: String,
        attached: String,
        trailingLine: Boolean,
    ) {
        val out = resolve(gap, 0, hasPrev = true, hasNext = hasNext, afterOpen = -1)
        assertEquals(trailing, gap.substring(0, out.trailingEnd))
        assertEquals(attached, gap.substring(out.attachStart))
        assertEquals(trailingLine, out.trailingLine)
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("firstGaps")
    fun `splits the gap behind an opening bracket`(
        name: String,
        gap: String,
        afterOpen: Int,
        attached: String,
    ) {
        val out = resolve(gap, afterOpen, hasPrev = false, hasNext = true, afterOpen = afterOpen)
        assertEquals(attached, gap.substring(out.attachStart))
        assertEquals(afterOpen, out.trailingEnd)
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("commas")
    fun `finds the comma`(
        name: String,
        gap: String,
        commaAt: Int,
    ) {
        assertEquals(commaAt, resolve(gap, 0, hasPrev = true, hasNext = true, afterOpen = -1).commaAt)
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("startsOfLines")
    fun `nothing trails a member whose value ends at the start of a line`(
        name: String,
        gap: String,
        prevEnd: Int,
        attached: String,
    ) {
        val out = resolve(gap, prevEnd, hasPrev = true, hasNext = true, afterOpen = -1)
        assertEquals(prevEnd, out.trailingEnd)
        assertEquals(false, out.trailingLine)
        assertEquals(attached, gap.substring(out.attachStart))
    }

    companion object {
        @JvmStatic
        fun gaps(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a line comment after the comma", ", // c\n  ", true, ", // c", "", true),
                Arguments.of("a comment on the next line leads", ",\n  // x\n  ", true, ",", "// x\n  ", false),
                Arguments.of(
                    "a blank line cuts the comments that lead",
                    ",\n  // x\n\n  // y\n  ",
                    true,
                    ",",
                    "// y\n  ",
                    false,
                ),
                Arguments.of("a whitespace-only line is blank", ",\n// x\n \n// y\n", true, ",", "// y\n", false),
                Arguments.of("a line comment without a comma", "  // c\n  // d\n  ", true, "  // c", "// d\n  ", true),
                Arguments.of(
                    "a block comment before the next key leads it",
                    ", /* a */ ",
                    true,
                    ",",
                    "/* a */ ",
                    false,
                ),
                Arguments.of("a block comment before the comma trails", " /* a */, ", true, " /* a */,", "", false),
                Arguments.of(
                    "a block comment at the end of the line trails",
                    ", /* a */\n",
                    true,
                    ", /* a */",
                    "",
                    false,
                ),
                Arguments.of(
                    "block and line comment on one line trail",
                    ", /* a */ // b\n",
                    true,
                    ", /* a */ // b",
                    "",
                    true,
                ),
                Arguments.of(
                    "two block comments before the key lead it",
                    ", /* a */ /* b */ ",
                    true,
                    ",",
                    "/* a */ /* b */ ",
                    false,
                ),
                Arguments.of(
                    "a block comment before the closing bracket trails",
                    ", /* a */",
                    false,
                    ", /* a */",
                    "",
                    false,
                ),
                Arguments.of("only a comma", ",", true, ",", "", false),
                Arguments.of("nothing", "", true, "", "", false),
                Arguments.of("a comma on its own line is left behind", "\n, ", true, "", "", false),
                Arguments.of("a comment behind a comma line leads", "\n,\n// x\n", true, "", "// x\n", false),
            )

        @JvmStatic
        fun firstGaps(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a comment on the bracket line stays", " // n1\n // n2\n ", 0, "// n2\n "),
                Arguments.of("own-line comments lead", "\n// n1\n// n2\n", 0, "// n1\n// n2\n"),
                Arguments.of("a blank line cuts them", "\n// n1\n\n// n2\n", 0, "// n2\n"),
                Arguments.of("only a comment on the bracket line", " // n1\n", 0, ""),
                Arguments.of("a block comment on the bracket line", " /* n1 */\n// n2\n", 0, "// n2\n"),
            )

        @JvmStatic
        fun commas(): Stream<Arguments> =
            Stream.of(
                Arguments.of("first", ",", 0),
                Arguments.of("after a comment", "/* a */ ,", 8),
                Arguments.of("on the next line", "// c\n, ", 5),
                Arguments.of("none", "// c\n", -1),
                Arguments.of("before a comment", ", // c", 0),
            )

        @JvmStatic
        fun startsOfLines(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a comment at the start of its line", "\n// c\n", 1, "// c\n"),
                Arguments.of("a comma and a comment", "\n,// c\n", 1, "// c\n"),
            )
    }
}
