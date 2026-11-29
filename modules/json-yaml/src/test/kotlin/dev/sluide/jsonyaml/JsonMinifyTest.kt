package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** Minify for JSON, JSONC and JSON Lines, and Reformat of JSON Lines. */
class JsonMinifyTest {
    private fun apply(
        text: String,
        outcome: FormatOutcome?,
    ): String =
        when (outcome) {
            is FormatOutcome.Changed -> text.substring(0, outcome.start) + outcome.text + text.substring(outcome.end)
            FormatOutcome.Unchanged -> text
            else -> error("unexpected $outcome")
        }

    private fun minified(
        text: String,
        dialect: JsonDialect = JsonDialect.JSONC,
        scope: FormatScope? = null,
    ) = apply(text, JsonFormat.minify(text, dialect, scope, 0))

    private fun linesReformatted(
        text: String,
        scope: FormatScope? = null,
    ) = apply(text, JsonFormat.reformat(text, JsonDialect.LINES, FormatIndent(false, 2), scope, 0))

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("minify")
    fun `minifies without whitespace comments and trailing commas`(
        name: String,
        input: String,
        expected: String,
    ) {
        assertEquals(expected, minified(input))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("minifyLines")
    fun `minifies JSON Lines per line`(
        name: String,
        input: String,
        expected: String,
    ) {
        assertEquals(expected, minified(input, JsonDialect.LINES))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("reformatLines")
    fun `reformats JSON Lines per line`(
        name: String,
        input: String,
        expected: String,
    ) {
        assertEquals(expected, linesReformatted(input))
    }

    @Test
    fun `reformats only the lines a selection touches`() {
        val text = "{\"a\":1}\n{\"b\":2}\n{\"c\":3}\n{\"d\":4}\n"
        // from inside line 2 to inside line 3
        assertEquals("{\"a\":1}\n{\"b\": 2}\n{\"c\": 3}\n{\"d\":4}\n", linesReformatted(text, FormatScope(10, 17)))
    }

    @Test
    fun `a selection ending at a line start does not touch that line`() {
        val text = "{\"a\":1}\n{\"b\":2}\n{\"c\":3}\n"
        assertEquals("{\"a\": 1}\n{\"b\": 2}\n{\"c\":3}\n", linesReformatted(text, FormatScope(0, 16)))
    }

    @Test
    fun `a line scope replaces from the first touched line to the end of the last`() {
        val text = "[1]\n[2 , 3]\n[4]\n"
        assertEquals(
            FormatOutcome.Changed(4, 11, "[2,3]", 4),
            JsonFormat.minify(text, JsonDialect.LINES, FormatScope(5, 6), 4),
        )
    }

    @Test
    fun `minifies only the value a selection covers`() {
        val text = "{\n  \"a\": [ 1, 2 ],\n  \"b\": [ 3 ]\n}"
        val inside = text.indexOf(",")
        assertEquals("{\n  \"a\": [1,2],\n  \"b\": [ 3 ]\n}", minified(text, scope = FormatScope(inside, inside + 1)))
    }

    @Test
    fun `a selection that touches no line changes nothing`() {
        // the selection is only the LF of a CRLF break after the last line
        assertEquals(
            FormatOutcome.Unchanged,
            JsonFormat.minify("[ 1 ]\r\n", JsonDialect.LINES, FormatScope(6, 7), 0),
        )
        // or only the byte order mark
        assertEquals(
            FormatOutcome.Unchanged,
            JsonFormat.minify("${Char(0xFEFF)}[ 1 ]\n", JsonDialect.LINES, FormatScope(0, 1), 0),
        )
    }

    @Test
    fun `a selection starting at the end of a line touches that line`() {
        assertEquals("[1]\n[ 2 ]\n", minified("[ 1 ]\n[ 2 ]\n", JsonDialect.LINES, FormatScope(5, 6)))
    }

    @Test
    fun `JSON Lines keep a byte order mark`() {
        val bom = Char(0xFEFF)
        assertEquals("$bom[1]\n", minified("$bom[ 1 ]\n", JsonDialect.LINES))
        assertEquals("$bom[ 1 ]\n[2]\n", minified("$bom[ 1 ]\n[ 2 ]\n", JsonDialect.LINES, FormatScope(8, 9)))
    }

    @Test
    fun `refuses invalid JSON Lines with the first bad line`() {
        assertEquals(
            FormatOutcome.Refused("Line 3 has a syntax error."),
            JsonFormat.minify("{}\n\n[1,\n{\"a\":}\n[2 3]\n", JsonDialect.LINES, null, 0),
        )
    }

    @Test
    fun `refuses a bad line outside the selected lines`() {
        assertEquals(
            FormatOutcome.Refused("Line 2 has a syntax error."),
            JsonFormat.reformat("{}\n{\n", JsonDialect.LINES, FormatIndent(false, 2), FormatScope(0, 1), 0),
        )
    }

    @Test
    fun `refuses a comment in a JSON Lines line`() {
        assertEquals(
            FormatOutcome.Refused("Line 2 has a syntax error."),
            JsonFormat.minify("1\n2 // c\n", JsonDialect.LINES, null, 0),
        )
    }

    @Test
    fun `refuses a comment in strict JSON`() {
        assertEquals(
            FormatOutcome.Refused("Line 1 has a syntax error."),
            JsonFormat.minify("[1 /* c */]", JsonDialect.STRICT, null, 0),
        )
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("unchanged")
    fun `leaves minified text alone`(
        name: String,
        input: String,
        dialect: JsonDialect,
    ) {
        assertEquals(FormatOutcome.Unchanged, JsonFormat.minify(input, dialect, null, 0))
    }

    @Test
    fun `leaves blank text alone`() {
        assertEquals(FormatOutcome.Unchanged, JsonFormat.minify("\n \n", JsonDialect.LINES, null, 0))
        assertEquals(
            FormatOutcome.Unchanged,
            JsonFormat.reformat("  ", JsonDialect.LINES, FormatIndent(false, 2), null, 0),
        )
    }

    companion object {
        @JvmStatic
        fun minify(): Stream<Arguments> =
            Stream.of(
                Arguments.of("object", "{\n  \"a\": [ 1, 2 ],\n  \"b\" : { }\n}\n", "{\"a\":[1,2],\"b\":{}}\n"),
                Arguments.of("no final newline", "{ \"a\" : 1 }", "{\"a\":1}"),
                Arguments.of("a file of comments without a final newline", "/* c */", ""),
                Arguments.of("line comment dropped", "[1, // c\n2]", "[1,2]"),
                Arguments.of("block comment dropped", "[1, /* c */ 2]", "[1,2]"),
                Arguments.of("comments around the root", "// a\n[1] /* b */\n// c\n", "[1]\n"),
                Arguments.of("trailing comma dropped", "[1,2,]", "[1,2]"),
                Arguments.of("trailing comma behind a comment", "{\"a\":1, // c\n}", "{\"a\":1}"),
                Arguments.of("comma before comments and next item kept", "[1 // c\n, /* d */ 2]", "[1,2]"),
                Arguments.of("scalars verbatim", "[ \"\\u00e9\\/\" , 1.0E3 ]", "[\"\\u00e9\\/\",1.0E3]"),
                Arguments.of("spaces in strings kept", "[\"a  b\"]", "[\"a  b\"]"),
                Arguments.of("only comments keep the final newline", "// a\n", "\n"),
            )

        @JvmStatic
        fun minifyLines(): Stream<Arguments> =
            Stream.of(
                Arguments.of("each line alone", "{ \"a\" : 1 }\n[ 1 , 2 ]\n", "{\"a\":1}\n[1,2]\n"),
                Arguments.of("blank lines kept", "[ 1 ]\n\n  \n[ 2 ]", "[1]\n\n  \n[2]"),
                Arguments.of("CRLF kept", "[ 1 ]\r\n[ 2 ]\r\n", "[1]\r\n[2]\r\n"),
                Arguments.of("leading and trailing space of a line dropped", "  [1]  \n", "[1]\n"),
            )

        @JvmStatic
        fun reformatLines(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "spaces after colon and comma",
                    "{\"a\":1,\"b\":[1,2]}\n",
                    "{\"a\": 1, \"b\": [1, 2]}\n",
                ),
                Arguments.of("no spaces inside brackets", "{ \"a\" : [ 1 , { } , [ ] ] }", "{\"a\": [1, {}, []]}"),
                Arguments.of("blank lines kept", "[1]\n\n \n[2]\n", "[1]\n\n \n[2]\n"),
                Arguments.of("no final newline", "[1,2]", "[1, 2]"),
                Arguments.of("scalar lines", "1\n\"a b\"\ntrue\n", "1\n\"a b\"\ntrue\n"),
            )

        @JvmStatic
        fun unchanged(): Stream<Arguments> =
            Stream.of(
                Arguments.of("object", "{\"a\":[1,2]}\n", JsonDialect.JSONC),
                Arguments.of("strict", "[1]", JsonDialect.STRICT),
                Arguments.of("lines", "[1]\n\n{\"a\":1}\n", JsonDialect.LINES),
            )
    }
}
