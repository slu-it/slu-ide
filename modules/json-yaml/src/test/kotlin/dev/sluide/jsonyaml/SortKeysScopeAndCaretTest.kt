package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** Sort Keys with a selection (the smallest value covering it is sorted) and where the caret goes. */
class SortKeysScopeAndCaretTest {
    private fun scopeOf(
        text: String,
        from: String,
        to: String = from,
    ) = FormatScope(text.indexOf(from), text.indexOf(to, text.indexOf(from)) + to.length)

    private val nested = """{"b": {"y": 1, "x": 2}, "a": {"d": 1, "c": 2}}"""

    @Test
    fun `a selection over two members sorts their object and what is inside, not the siblings`() {
        val scope = scopeOf(nested, "\"y\": 1", "\"x\": 2")
        assertEquals(
            """{"b": {"x": 2, "y": 1}, "a": {"d": 1, "c": 2}}""",
            JsonSortKeysTest.sortedJson(nested, JsonDialect.JSONC, scope),
        )
    }

    @Test
    fun `a selection inside one member value sorts only that value`() {
        val text = """{"b": {"y": {"q": 1, "p": 2}, "x": 2}, "a": 1}"""
        assertEquals(
            """{"b": {"y": {"p": 2, "q": 1}, "x": 2}, "a": 1}""",
            JsonSortKeysTest.sortedJson(text, JsonDialect.JSONC, scopeOf(text, "\"q\": 1")),
        )
    }

    @Test
    fun `a selection that touches a key gets the object around it`() {
        assertEquals(
            """{"b": {"x": 2, "y": 1}, "a": {"d": 1, "c": 2}}""",
            JsonSortKeysTest.sortedJson(nested, JsonDialect.JSONC, scopeOf(nested, "\"y\"")),
        )
    }

    @Test
    fun `a selection inside a scalar changes nothing`() {
        val scope = scopeOf(nested, "1")
        assertEquals(nested, JsonSortKeysTest.sortedJson(nested, JsonDialect.JSONC, scope))
    }

    @Test
    fun `a selection over the whole text sorts everything`() {
        assertEquals(
            """{"a": {"c": 2, "d": 1}, "b": {"x": 2, "y": 1}}""",
            JsonSortKeysTest.sortedJson(nested, JsonDialect.JSONC, FormatScope(0, nested.length)),
        )
    }

    @Test
    fun `the replaced range is the value that was sorted`() {
        val scope = scopeOf(nested, "\"y\": 1", "\"x\": 2")
        val outcome = SortKeys.json(nested, JsonDialect.JSONC, scope, 0) as FormatOutcome.Changed
        assertEquals(nested.indexOf("{\"y\""), outcome.start)
        assertEquals(nested.indexOf("}, \"a\"") + 1, outcome.end)
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("syntaxErrors")
    fun `refuses invalid text with the line of the error, also with a selection`(
        name: String,
        text: String,
        dialect: JsonDialect,
        line: Int,
    ) {
        val expected = FormatOutcome.Refused("Line $line has a syntax error.")
        assertEquals(expected, SortKeys.json(text, dialect, null, 0))
        assertEquals(expected, SortKeys.json(text, dialect, FormatScope(0, 3), 0))
    }

    @Test
    fun `JSON Lines sorts the lines a selection touches`() {
        val text = "{\"b\":1,\"a\":2}\n{\"d\":1,\"c\":2}\n{\"f\":1,\"e\":2}\n"
        val scope = FormatScope(text.indexOf("\"d\""), text.indexOf("\"c\""))
        val outcome = SortKeys.json(text, JsonDialect.LINES, scope, 0) as FormatOutcome.Changed
        assertEquals(text.indexOf("{\"d\""), outcome.start)
        assertEquals(text.indexOf("\n{\"f\""), outcome.end)
        assertEquals("{\"c\":2,\"d\":1}", outcome.text)
    }

    companion object {
        @JvmStatic
        fun syntaxErrors(): Stream<Arguments> =
            Stream.of(
                Arguments.of("missing colon", "{\"a\": 1,\n \"b\" 2}", JsonDialect.JSONC, 2),
                Arguments.of("a comment in strict JSON", "{\n\"b\": 1, // c\n\"a\": 2}", JsonDialect.STRICT, 2),
                Arguments.of("a trailing comma in strict JSON", "{\"a\":1,\n}", JsonDialect.STRICT, 1),
                Arguments.of("a bad line", "{\"a\":1}\n{\"b\":}\n", JsonDialect.LINES, 2),
                Arguments.of("a comment in JSON Lines", "{\"a\":1}\n{\"b\":1} // x\n", JsonDialect.LINES, 2),
            )
    }
}
