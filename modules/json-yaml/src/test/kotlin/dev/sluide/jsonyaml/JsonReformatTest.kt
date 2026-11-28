package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** Layout of Reformat for JSON and JSONC: input to output tables. */
class JsonReformatTest {
    private val spaces2 = FormatIndent(false, 2)

    /** The text after the edit the transform asked for. */
    private fun reformatted(
        text: String,
        dialect: JsonDialect = JsonDialect.JSONC,
        indent: FormatIndent = spaces2,
    ): String =
        when (val outcome = JsonFormat.reformat(text, dialect, indent, null, 0)) {
            is FormatOutcome.Changed -> text.substring(0, outcome.start) + outcome.text + text.substring(outcome.end)
            FormatOutcome.Unchanged -> text
            else -> error("unexpected $outcome")
        }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("layouts")
    fun `lays out members and elements one per line`(
        name: String,
        input: String,
        expected: String,
    ) {
        assertEquals(expected, reformatted(input))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("comments")
    fun `keeps comments where they were`(
        name: String,
        input: String,
        expected: String,
    ) {
        assertEquals(expected, reformatted(input))
    }

    @Test
    fun `indents with a tab per level`() {
        assertEquals("{\n\t\"a\": [\n\t\t1\n\t]\n}", reformatted("{\"a\":[1]}", indent = FormatIndent(true, 4)))
    }

    @Test
    fun `indents with four spaces per level`() {
        assertEquals(
            "{\n    \"a\": [\n        1\n    ]\n}",
            reformatted("{\"a\":[1]}", indent = FormatIndent(false, 4)),
        )
    }

    @Test
    fun `refuses a comment in strict JSON with its line`() {
        assertEquals(
            FormatOutcome.Refused("Line 2 has a syntax error."),
            JsonFormat.reformat("{\n// c\n\"a\":1}", JsonDialect.STRICT, spaces2, null, 0),
        )
    }

    @Test
    fun `refuses a trailing comma in strict JSON`() {
        assertEquals(
            FormatOutcome.Refused("Line 1 has a syntax error."),
            JsonFormat.reformat("[1,]", JsonDialect.STRICT, spaces2, null, 0),
        )
    }

    @Test
    fun `refuses invalid text with the line of the error`() {
        assertEquals(
            FormatOutcome.Refused("Line 3 has a syntax error."),
            JsonFormat.reformat("{\n\"a\": 1,\n\"b\" 2}", JsonDialect.JSONC, spaces2, null, 0),
        )
    }

    @Test
    fun `replaces the whole document`() {
        val input = "[1,2]"
        assertEquals(
            FormatOutcome.Changed(0, 5, "[\n  1,\n  2\n]", 12),
            JsonFormat.reformat(input, JsonDialect.JSONC, spaces2, null, input.length),
        )
    }

    @Test
    fun `keeps a byte order mark and CRLF line breaks`() {
        val bom = Char(0xFEFF)
        assertEquals("$bom[\r\n  1,\r\n  2\r\n]\r\n", reformatted("$bom[1,\r\n2]\r\n"))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("unchanged")
    fun `leaves formatted text alone`(
        name: String,
        input: String,
    ) {
        assertEquals(FormatOutcome.Unchanged, JsonFormat.reformat(input, JsonDialect.JSONC, spaces2, null, 0))
    }

    @Test
    fun `leaves text of a byte order mark and whitespace alone`() {
        val bom = Char(0xFEFF)
        assertEquals(FormatOutcome.Unchanged, JsonFormat.reformat("$bom \n", JsonDialect.JSONC, spaces2, null, 0))
        assertEquals(FormatOutcome.Unchanged, JsonFormat.minify("$bom \n", JsonDialect.LINES, null, 0))
    }

    @Test
    fun `a scoped reformat leaves the byte order mark alone`() {
        val text = "${Char(0xFEFF)}{\"a\":[1,2]}"
        assertEquals(
            FormatOutcome.Changed(6, 11, "[\n  1,\n  2\n]", 0),
            JsonFormat.reformat(text, JsonDialect.JSONC, spaces2, FormatScope(6, 7), 0),
        )
    }

    @Test
    fun `a scoped container opened right before a line break takes its line's indentation`() {
        val text = "{\n    \"k\":\n    [\n1]\n}"
        val open = text.indexOf('[')
        assertEquals(
            FormatOutcome.Changed(open, open + 4, "[\n      1\n    ]", 0),
            JsonFormat.reformat(text, JsonDialect.JSONC, spaces2, FormatScope(open, open + 1), 0),
        )
    }

    @Test
    fun `leaves blank text alone`() {
        assertEquals(FormatOutcome.Unchanged, JsonFormat.reformat(" \n\t", JsonDialect.JSONC, spaces2, null, 1))
    }

    companion object {
        @JvmStatic
        fun layouts(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "object",
                    """{"a":1,"b":[1,2],"c":{"d":null}}""",
                    """
{
  "a": 1,
  "b": [
    1,
    2
  ],
  "c": {
    "d": null
  }
}""".trimStart(),
                ),
                Arguments.of("space after the colon", """{"a"   :   true}""", "{\n  \"a\": true\n}"),
                Arguments.of("empty containers", """{"a":{},"b":[ ]}""", "{\n  \"a\": {},\n  \"b\": []\n}"),
                Arguments.of("empty root", "[ ]", "[]"),
                Arguments.of("trailing comma kept", "[1,2,]", "[\n  1,\n  2,\n]"),
                Arguments.of("trailing comma in an object", """{"a":1,}""", "{\n  \"a\": 1,\n}"),
                Arguments.of("blank lines collapse to one", "[1,\n\n\n\n2]", "[\n  1,\n\n  2\n]"),
                Arguments.of("no blank at container start", "[\n\n1,\n2\n\n]", "[\n  1,\n  2\n]"),
                Arguments.of("no blank at the start of the file", "\n\n[1]", "[\n  1\n]"),
                Arguments.of("final newline kept", "[1]\n", "[\n  1\n]\n"),
                Arguments.of("no final newline", "[1]  ", "[\n  1\n]"),
                Arguments.of("one final newline for many", "[1]\n\n\n", "[\n  1\n]\n"),
                Arguments.of(
                    "scalars verbatim",
                    "[\"\\u00e9\\/\",1.0E3,-0,true,false,null]",
                    "[\n  \"\\u00e9\\/\",\n  1.0E3,\n  -0,\n  true,\n  false,\n  null\n]",
                ),
                Arguments.of("scalar root", "  \"x\"  ", "\"x\""),
                Arguments.of("string values", """{"a":"b"}""", "{\n  \"a\": \"b\"\n}"),
                Arguments.of(
                    "blank line between members",
                    "{\"a\":1,\n\n\n\"b\":2}",
                    "{\n  \"a\": 1,\n\n  \"b\": 2\n}",
                ),
                Arguments.of("a lone carriage return is a line break", "[1,\r2]", "[\n  1,\n  2\n]"),
                Arguments.of("two lone carriage returns are a blank line", "[1,\r\r2]", "[\n  1,\n\n  2\n]"),
                Arguments.of("CRLF is one line break", "[1,\r\n2]", "[\r\n  1,\r\n  2\r\n]"),
                Arguments.of("two CRLF are a blank line", "[1,\r\n\r\n2]", "[\r\n  1,\r\n\r\n  2\r\n]"),
                Arguments.of(
                    "hundreds of line breaks are one blank line",
                    "[1," + "\n".repeat(300) + "2]",
                    "[\n  1,\n\n  2\n]",
                ),
                Arguments.of("a carriage return as final newline", "[1]\r", "[\n  1\n]\n"),
                Arguments.of("non-BMP text", "[\"😀\"]", "[\n  \"😀\"\n]"),
            )

        @JvmStatic
        fun comments(): Stream<Arguments> =
            Stream.of(
                Arguments.of("trailing after a comma", "[1, // c\n2]", "[\n  1, // c\n  2\n]"),
                Arguments.of("trailing before the comma on the next line", "[1 // c\n, 2]", "[\n  1, // c\n  2\n]"),
                Arguments.of("trailing after the last value", "[1, 2 // c\n]", "[\n  1,\n  2 // c\n]"),
                Arguments.of("trailing block comment before the comma", "[1 /* c */\n, 2]", "[\n  1, /* c */\n  2\n]"),
                Arguments.of("block comment right before the comma", "[1 /* c */, 2]", "[\n  1 /* c */,\n  2\n]"),
                Arguments.of("trailing after an opening bracket", "[ // c\n1]", "[ // c\n  1\n]"),
                Arguments.of("own line at the start", "[\n// c\n1]", "[\n  // c\n  1\n]"),
                Arguments.of("own line in the middle", "[1,\n  // c\n2]", "[\n  1,\n  // c\n  2\n]"),
                Arguments.of("own line at the end", "[1,\n// c\n]", "[\n  1,\n  // c\n]"),
                Arguments.of("own line after a value without comma", "[1\n// c\n]", "[\n  1\n  // c\n]"),
                Arguments.of("inline block before a value", "[1, /* x */ 2]", "[\n  1,\n  /* x */ 2\n]"),
                Arguments.of("two inline blocks before a value", "[/* a */ /* b */ 1]", "[\n  /* a */ /* b */ 1\n]"),
                Arguments.of("inline block before a key", "{/* x */ \"a\": 1}", "{\n  /* x */ \"a\": 1\n}"),
                Arguments.of("between key and colon", "{\"a\" /* c */ : 1}", "{\n  \"a\" /* c */ : 1\n}"),
                Arguments.of("between colon and value", "{\"a\": /* c */ 1}", "{\n  \"a\": /* c */ 1\n}"),
                Arguments.of(
                    "line comment between key and colon",
                    "{\"a\" // c\n: 1}",
                    "{\n  \"a\" // c\n    : 1\n}",
                ),
                Arguments.of(
                    "line comment between colon and value",
                    "{\"a\": // c\n1}",
                    "{\n  \"a\": // c\n    1\n}",
                ),
                Arguments.of(
                    "line comment between colon and a container",
                    "{\"a\": // c\n{\"b\":1}}",
                    "{\n  \"a\": // c\n    {\n      \"b\": 1\n    }\n}",
                ),
                Arguments.of("before the root", "// top\n[1]", "// top\n[\n  1\n]"),
                Arguments.of("before the root with a blank line", "// top\n\n\n[1]", "// top\n\n[\n  1\n]"),
                Arguments.of("inline before the root", "/* a */ [1]", "/* a */ [\n  1\n]"),
                Arguments.of("after the root", "[1]\n// end\n", "[\n  1\n]\n// end\n"),
                Arguments.of("trailing after the root", "[1] // end", "[\n  1\n] // end"),
                Arguments.of("block comment after the root", "[1] /* end */", "[\n  1\n] /* end */"),
                Arguments.of("comment after a string element", "[\"a\", // c\n\"b\"]", "[\n  \"a\", // c\n  \"b\"\n]"),
                Arguments.of(
                    "two line comments between key and colon",
                    "{\"a\" // c1\n// c2\n: 1}",
                    "{\n  \"a\" // c1\n    // c2\n    : 1\n}",
                ),
                Arguments.of(
                    "line comments in two members",
                    "{\"a\": // c\n1,\"b\": // d\n2}",
                    "{\n  \"a\": // c\n    1,\n  \"b\": // d\n    2\n}",
                ),
                Arguments.of(
                    "line comment between colon and value, then a sibling",
                    "{\"a\": // c\n[1],\"b\":2}",
                    "{\n  \"a\": // c\n    [\n      1\n    ],\n  \"b\": 2\n}",
                ),
                Arguments.of("only a comment in an empty array", "[ /* c */ ]", "[ /* c */\n]"),
                Arguments.of("only a line comment in an empty object", "{ // c\n}", "{ // c\n}"),
                Arguments.of("blank line after a comment kept", "[1,\n// c\n\n2]", "[\n  1,\n  // c\n\n  2\n]"),
                Arguments.of("a comment in a nested empty container", "[{ /* c */ }]", "[\n  { /* c */\n  }\n]"),
            )

        @JvmStatic
        fun unchanged(): Stream<Arguments> =
            Stream.of(
                Arguments.of("object", "{\n  \"a\": [\n    1\n  ]\n}\n"),
                Arguments.of("comments", "[\n  1, // c\n\n  // d\n  2\n]"),
                Arguments.of("empty", "{}"),
            )
    }
}
