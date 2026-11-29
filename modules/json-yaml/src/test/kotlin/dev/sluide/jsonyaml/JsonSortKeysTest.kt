package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** Sort Keys for JSON, JSONC and JSON Lines: the members move, everything between them stays. */
class JsonSortKeysTest {
    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("sorts")
    fun `sorts the keys and keeps the layout`(
        name: String,
        input: String,
        expected: String,
    ) {
        assertEquals(expected, sortedJson(input))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("sorts")
    fun `every expected output holds the data of its input`(
        name: String,
        input: String,
        expected: String,
    ) {
        val data = JsonSortCanonical.of(input, JsonDialect.JSONC).hash
        assertNotNull(data)
        assertEquals(data, JsonSortCanonical.of(expected, JsonDialect.JSONC).hash)
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("lines")
    fun `every expected line output holds the data of its input`(
        name: String,
        input: String,
        expected: String,
    ) {
        val data = JsonSortCanonical.of(input, JsonDialect.LINES).hash
        assertNotNull(data)
        assertEquals(data, JsonSortCanonical.of(expected, JsonDialect.LINES).hash)
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("lines")
    fun `sorts JSON Lines per line`(
        name: String,
        input: String,
        expected: String,
    ) {
        assertEquals(expected, sortedJson(input, JsonDialect.LINES))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("unchanged")
    fun `is unchanged when nothing has to move`(
        name: String,
        input: String,
        dialect: JsonDialect,
    ) {
        assertEquals(FormatOutcome.Unchanged, SortKeys.json(input, dialect, null, 0))
    }

    companion object {
        fun sortedJson(
            text: String,
            dialect: JsonDialect = JsonDialect.JSONC,
            scope: FormatScope? = null,
            caret: Int = 0,
        ): String =
            when (val outcome = SortKeys.json(text, dialect, scope, caret)) {
                is FormatOutcome.Changed -> {
                    text.substring(0, outcome.start) + outcome.text +
                        text.substring(outcome.end)
                }

                FormatOutcome.Unchanged -> {
                    text
                }

                else -> {
                    error("unexpected $outcome")
                }
            }

        @JvmStatic
        fun sorts(): Stream<Arguments> =
            Stream.of(
                Arguments.of("one line", """{"b": 1, "a": 2}""", """{"a": 2, "b": 1}"""),
                Arguments.of(
                    "nested objects and arrays of objects",
                    """{"b": {"y": 1, "x": 2}, "a": [ {"d":1,"c":2} ]}""",
                    """{"a": [ {"c":2,"d":1} ], "b": {"x": 2, "y": 1}}""",
                ),
                Arguments.of(
                    "one member per line",
                    "{\n  \"b\": 1,\n  \"a\": 2\n}",
                    "{\n  \"a\": 2,\n  \"b\": 1\n}",
                ),
                Arguments.of(
                    "a blank line stays between the same slots",
                    "{\"b\": 1,\n\n  \"a\": 2}",
                    "{\"a\": 2,\n\n  \"b\": 1}",
                ),
                Arguments.of(
                    "a member moves with the comments above it",
                    "{\n  // about b\n  \"b\": 1,\n  // about a\n  \"a\": 2\n}",
                    "{\n  // about a\n  \"a\": 2,\n  // about b\n  \"b\": 1\n}",
                ),
                Arguments.of(
                    "a trailing comment after the comma moves with its member",
                    "{\n  \"b\": 1, // one\n  \"a\": 2 // two\n}",
                    "{\n  \"a\": 2, // two\n  \"b\": 1 // one\n}",
                ),
                Arguments.of(
                    "a comment behind a blank line stays at the start",
                    "{\n  // header\n\n  \"b\": 1,\n  \"a\": 2\n}",
                    "{\n  // header\n\n  \"a\": 2,\n  \"b\": 1\n}",
                ),
                Arguments.of(
                    "a comment on the line of the brace stays",
                    "{ // note\n  \"b\": 1,\n  \"a\": 2\n}",
                    "{ // note\n  \"a\": 2,\n  \"b\": 1\n}",
                ),
                Arguments.of(
                    "an own-line comment after the last member stays at the end",
                    "{\n  \"b\": 1,\n  \"a\": 2\n  // end\n}",
                    "{\n  \"a\": 2,\n  \"b\": 1\n  // end\n}",
                ),
                Arguments.of(
                    "a block comment before the comma moves with its member",
                    """{"b": 1 /* x */, "a": 2}""",
                    """{"a": 2, "b": 1 /* x */}""",
                ),
                Arguments.of(
                    "a JSONC trailing comma stays after the last member",
                    """{"b": 1, "a": 2,}""",
                    """{"a": 2, "b": 1,}""",
                ),
                Arguments.of(
                    "keys compare by their decoded value",
                    """{"b": 1, "a": 2}""",
                    """{"a": 2, "b": 1}""",
                ),
                Arguments.of(
                    "duplicate keys keep their order",
                    """{"b": 1, "a": 2, "b": 3, "a": 4}""",
                    """{"a": 2, "a": 4, "b": 1, "b": 3}""",
                ),
                Arguments.of(
                    "natural and case-insensitive",
                    """{"a10": 1, "a2": 2, "A1": 3}""",
                    """{"A1": 3, "a2": 2, "a10": 1}""",
                ),
                Arguments.of(
                    "arrays keep their order, the objects in them are sorted",
                    """[3, 1, {"b": 1, "a": 2}]""",
                    """[3, 1, {"a": 2, "b": 1}]""",
                ),
                Arguments.of(
                    "a member keeps its inner layout",
                    "{\"b\": {\n    \"y\": [1,\n 2],\n    \"x\": 0\n  },\n  \"a\": 1}",
                    "{\"a\": 1,\n  \"b\": {\n    \"x\": 0,\n    \"y\": [1,\n 2]\n  }}",
                ),
                Arguments.of(
                    "a line comment that moves to the end does not swallow the bracket",
                    "{\"b\": 1, // c\n \"a\": 2}",
                    "{\"a\": 2,\n \"b\": 1 // c\n}",
                ),
                Arguments.of(
                    "the same inside an array",
                    "[{\"b\": 1, // c\n \"a\": 2}, 3]",
                    "[{\"a\": 2,\n \"b\": 1 // c\n}, 3]",
                ),
                Arguments.of(
                    "a block comment before the next key leads that key",
                    "{\"b\": 1, /* x */ \"a\": 2}",
                    "{/* x */ \"a\": 2, \"b\": 1}",
                ),
                Arguments.of(
                    "a block comment at the end of the line trails its member",
                    "{\"b\": 1, /* x */\n \"a\": 2}",
                    "{\"a\": 2,\n \"b\": 1 /* x */}",
                ),
                Arguments.of(
                    "a comma on the next line is rebuilt behind the member",
                    "{\"b\": 1 // c\n , \"a\": 2}",
                    "{\"a\": 2,\n  \"b\": 1 // c\n}",
                ),
                Arguments.of(
                    "only the comments with no blank line above the key move with it",
                    "{\n  // a1\n  // a2\n  \"b\": 1,\n  // x1\n\n  // x2\n  \"a\": 2\n}",
                    "{\n  // x2\n  \"a\": 2,\n  // x1\n\n  // a1\n  // a2\n  \"b\": 1\n}",
                ),
                Arguments.of(
                    "a comment below the one on the brace line leads the first key",
                    "{ // n1\n // n2\n \"b\": 1, \"a\": 2}",
                    "{ // n1\n \"a\": 2, // n2\n \"b\": 1}",
                ),
                Arguments.of(
                    "CRLF line breaks stay",
                    "{\r\n  \"b\": 1,\r\n  \"a\": 2\r\n}",
                    "{\r\n  \"a\": 2,\r\n  \"b\": 1\r\n}",
                ),
                Arguments.of(
                    "a block comment before the closing bracket trails the last member",
                    "{\"b\": 1, \"a\": 2 /* e */}",
                    "{\"a\": 2, /* e */ \"b\": 1}",
                ),
                Arguments.of(
                    "a comment after a trailing comma stays at the end",
                    "{\"b\": 1, \"a\": 2,\n // end\n}",
                    "{\"a\": 2, \"b\": 1,\n // end\n}",
                ),
                Arguments.of(
                    "a byte order mark stays",
                    "\uFEFF{\"b\": 1, \"a\": 2}",
                    "\uFEFF{\"a\": 2, \"b\": 1}",
                ),
                Arguments.of(
                    "values of every kind inside arrays of an object",
                    "{\"b\": [1, \"x\", true, null, [2, {\"z\": 1, \"y\": 2}]], \"a\": {\"d\": [{\"q\": 1, \"p\": 2}], \"c\": \"s\"}}",
                    "{\"a\": {\"c\": \"s\", \"d\": [{\"p\": 2, \"q\": 1}]}, \"b\": [1, \"x\", true, null, [2, {\"y\": 2, \"z\": 1}]]}",
                ),
                Arguments.of(
                    "a string array before the next key is not a key",
                    "{\"c\": [\"b\", \"a\"], \"b\": 1, \"a\": [[\"y\"], \"x\"]}",
                    "{\"a\": [[\"y\"], \"x\"], \"b\": 1, \"c\": [\"b\", \"a\"]}",
                ),
                Arguments.of(
                    "an object as the last value after an array",
                    "{\"b\": [1], \"a\": {\"y\": 1, \"x\": [2]}}",
                    "{\"a\": {\"x\": [2], \"y\": 1}, \"b\": [1]}",
                ),
                Arguments.of(
                    "an ordered object with sorted objects in two members",
                    "{\"a\": {\"y\": 1, \"x\": 2}, \"b\": {\"d\": 1, \"c\": 2}}",
                    "{\"a\": {\"x\": 2, \"y\": 1}, \"b\": {\"c\": 2, \"d\": 1}}",
                ),
                Arguments.of(
                    "a line comment before CRLF does not get another line break",
                    "{\"b\": 1, // c\r\n \"a\": 2\r\n}",
                    "{\"a\": 2,\r\n \"b\": 1 // c\r\n}",
                ),
                Arguments.of(
                    "a trailing comma on its own line is rebuilt behind the member",
                    "{\"b\": 1, \"a\": 2\n ,\n}",
                    "{\"a\": 2, \"b\": 1,\n \n}",
                ),
                Arguments.of(
                    "a member without comments after one with a line comment",
                    "{\"a\": 1, // x\n \"c\": 2\n , \"b\": 3}",
                    "{\"a\": 1, // x\n \"b\": 3,\n  \"c\": 2}",
                ),
                Arguments.of(
                    "a line comment on a member in the middle",
                    "{\"c\": 1, // k\n \"b\": 2, // x\n \"a\": 3}",
                    "{\"a\": 3,\n \"b\": 2, // x\n \"c\": 1 // k\n}",
                ),
                Arguments.of(
                    "a line comment that moves to the end keeps the line break behind it",
                    "{\n \"c\": 1, // k\n \"a\": 2\n}",
                    "{\n \"a\": 2,\n \"c\": 1 // k\n}",
                ),
                Arguments.of(
                    "a comment deeper than the next key trails the member above it",
                    "{\n  \"b\": 1,\n    // deeper\n  \"a\": 2\n}",
                    "{\n  \"a\": 2,\n  \"b\": 1\n    // deeper\n}",
                ),
                Arguments.of(
                    "a block comment before the comma trails, with the next key on the line",
                    "{\"b\": 1 /* b */, \"a\": 2}",
                    "{\"a\": 2, \"b\": 1 /* b */}",
                ),
                Arguments.of(
                    "a block comment after the comma at the end of the line stays with its member",
                    "{\n\"b\": 1, /* b */\n\"a\": 2\n}",
                    "{\n\"a\": 2,\n\"b\": 1 /* b */\n}",
                ),
                Arguments.of(
                    "a block comment that spans lines before the key leads it",
                    "{\"b\": 1, /* x */ /* multi\nline */ \"a\": 2}",
                    "{/* x */ /* multi\nline */ \"a\": 2, \"b\": 1}",
                ),
                Arguments.of(
                    "one block comment trails, the next one on its line leads",
                    "{\n\"b\": 1, /* x */\n/* y */ \"a\": 2\n}",
                    "{\n/* y */ \"a\": 2,\n\"b\": 1 /* x */\n}",
                ),
                Arguments.of(
                    "a line comment moves to the end in front of a line break",
                    "{\n  \"b\": 1, // b\n  \"a\": 2\n}",
                    "{\n  \"a\": 2,\n  \"b\": 1 // b\n}",
                ),
                Arguments.of(
                    "a line comment moves to the end in front of a space and the bracket",
                    "{\n  \"b\": 1, // b\n  \"a\": 2 }",
                    "{\n  \"a\": 2,\n  \"b\": 1 // b\n }",
                ),
                Arguments.of(
                    "a deeper comma on its own line stays in the gap",
                    "{\n  \"b\": 1\n    ,\n  \"a\": 2\n}",
                    "{\n  \"a\": 2,\n    \n  \"b\": 1\n}",
                ),
                Arguments.of(
                    "a deeper comment behind a blank line stays in the gap",
                    "{\n  \"b\": 1,\n\n    // deeper\n  \"a\": 2\n}",
                    "{\n  \"a\": 2,\n\n    // deeper\n  \"b\": 1\n}",
                ),
                Arguments.of(
                    "two deeper comments in a row trail the member above",
                    "{\n  \"b\": 1,\n    // d1\n    // d2\n  \"a\": 2\n}",
                    "{\n  \"a\": 2,\n  \"b\": 1\n    // d1\n    // d2\n}",
                ),
                Arguments.of(
                    "a comment deeper by tabs trails the member above",
                    "{\n\t\"b\": 1,\n\t\t// deeper\n\t\"a\": 2\n}",
                    "{\n\t\"a\": 2,\n\t\"b\": 1\n\t\t// deeper\n}",
                ),
                Arguments.of(
                    "a block comment over two lines trails, a deeper line comment follows it",
                    "{\n  \"b\": 1, /* x\n  y */\n    // deeper\n  \"a\": 2\n}",
                    "{\n  \"a\": 2,\n  \"b\": 1 /* x\n  y */\n    // deeper\n}",
                ),
                Arguments.of("already sorted", """{"a": 1, "b": 2}""", """{"a": 1, "b": 2}"""),
            )

        @JvmStatic
        fun lines(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "each line",
                    "{\"b\":1,\"a\":2}\n{\"d\":1,\"c\":2}\n",
                    "{\"a\":2,\"b\":1}\n{\"c\":2,\"d\":1}\n",
                ),
                Arguments.of(
                    "CRLF lines",
                    "{\"b\":1,\"a\":2}\r\n{\"d\":1,\"c\":2}\r\n",
                    "{\"a\":2,\"b\":1}\r\n{\"c\":2,\"d\":1}\r\n",
                ),
                Arguments.of(
                    "a whitespace-only line stays",
                    "{\"b\":1,\"a\":2}\n  \n[{\"y\":1,\"x\":2}]",
                    "{\"a\":2,\"b\":1}\n  \n[{\"x\":2,\"y\":1}]",
                ),
                Arguments.of("a byte order mark stays", "\uFEFF{\"b\":1,\"a\":2}\n", "\uFEFF{\"a\":2,\"b\":1}\n"),
                Arguments.of(
                    "blank lines stay",
                    "{\"b\":1,\"a\":2}\n\n[{\"y\":1,\"x\":2}]",
                    "{\"a\":2,\"b\":1}\n\n[{\"x\":2,\"y\":1}]",
                ),
            )

        @JvmStatic
        fun unchanged(): Stream<Arguments> =
            Stream.of(
                Arguments.of("sorted", """{"a": 1, "B": 2, "c": {"x": 1, "y": 2}}""", JsonDialect.JSONC),
                Arguments.of("empty text", "", JsonDialect.JSONC),
                Arguments.of("blank text", " \n\t", JsonDialect.STRICT),
                Arguments.of("empty containers", "{}", JsonDialect.STRICT),
                Arguments.of("no objects", "[3, 1, 2]", JsonDialect.STRICT),
                Arguments.of("a scalar", "\"b\"", JsonDialect.STRICT),
                Arguments.of("a comma on its own line", "{\"a\": 1 // c\n, \"b\": 2}", JsonDialect.JSONC),
                Arguments.of(
                    "equal keys with a comma on its own line",
                    "{\"a\": 1 // c\n, \"a\": 2}",
                    JsonDialect.JSONC,
                ),
                Arguments.of("sorted lines", "{\"a\":1}\n\n{\"a\":1,\"b\":2}\n", JsonDialect.LINES),
            )
    }
}
