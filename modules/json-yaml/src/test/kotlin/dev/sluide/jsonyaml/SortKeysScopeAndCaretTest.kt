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

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("carets")
    fun `the caret moves with its member`(
        name: String,
        input: String,
        expected: String,
    ) {
        val text = input.replace("|", "")
        val outcome = SortKeys.json(text, JsonDialect.JSONC, null, input.indexOf('|')) as FormatOutcome.Changed
        assertEquals(expected.replace("|", ""), outcome.text)
        assertEquals(expected.indexOf('|'), outcome.caret)
    }

    private val doubled = "b:\n  y: 1\n  x: 2\na:\n  d: 1\n  c: 2\n"

    @Test
    fun `YAML sorts the mapping a selection covers, not its siblings`() {
        val scope = scopeOf(doubled, "y: 1", "x: 2")
        assertEquals(
            "b:\n  x: 2\n  y: 1\na:\n  d: 1\n  c: 2\n",
            YamlSortKeysTest.sortedYaml(doubled, scope),
        )
    }

    @Test
    fun `YAML gives a selection that touches a key the mapping around it`() {
        assertEquals(
            "b:\n  x: 2\n  y: 1\na:\n  d: 1\n  c: 2\n",
            YamlSortKeysTest.sortedYaml(doubled, scopeOf(doubled, "y")),
        )
    }

    @Test
    fun `YAML sorts everything when the selection spans two members of the root`() {
        assertEquals(
            "a:\n  c: 2\n  d: 1\nb:\n  x: 2\n  y: 1\n",
            YamlSortKeysTest.sortedYaml(doubled, scopeOf(doubled, "y: 1", "c: 2")),
        )
    }

    @Test
    fun `YAML selection inside a scalar changes nothing`() {
        assertEquals(doubled, YamlSortKeysTest.sortedYaml(doubled, scopeOf(doubled, "1")))
    }

    @Test
    fun `YAML sorts a sequence selection with the mappings in it`() {
        val text = "k:\n  - b: 1\n    a: 2\n  - d: 1\n    c: 2\nz: {y: 1, x: 2}\n"
        val scope = scopeOf(text, "- b: 1", "c: 2")
        assertEquals(
            "k:\n  - a: 2\n    b: 1\n  - c: 2\n    d: 1\nz: {y: 1, x: 2}\n",
            YamlSortKeysTest.sortedYaml(text, scope),
        )
    }

    @Test
    fun `YAML sorts only the document a selection is in`() {
        val text = "b: 1\na: 2\n---\nd: 1\nc: 2\n"
        assertEquals(
            "b: 1\na: 2\n---\nc: 2\nd: 1\n",
            YamlSortKeysTest.sortedYaml(text, scopeOf(text, "d: 1", "c: 2")),
        )
    }

    @Test
    fun `YAML replaces the mapping that was sorted, with the comments above its first member`() {
        val text = "m:\n  # about q\n  q: 1\n  p: 2\nz: 0\n"
        val outcome = SortKeys.yaml(text, scopeOf(text, "q: 1", "p: 2"), 0) as FormatOutcome.Changed
        assertEquals(text.indexOf("# about q"), outcome.start)
        assertEquals(text.indexOf("\nz: 0"), outcome.end)
        assertEquals("p: 2\n  # about q\n  q: 1", outcome.text)
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("yamlCarets")
    fun `YAML moves the caret with its member`(
        name: String,
        input: String,
        expected: String,
    ) {
        val text = input.replace("|", "")
        val outcome = SortKeys.yaml(text, null, input.indexOf('|')) as FormatOutcome.Changed
        assertEquals(0, outcome.start)
        assertEquals(expected.replace("|", ""), outcome.text)
        assertEquals(expected.indexOf('|'), outcome.caret)
    }

    private val threeLines = "{\"b\":1,\"a\":2}\n{\"d\":1,\"c\":2}\n{\"f\":1,\"e\":2}\n"

    private fun linesResult(scope: FormatScope) = JsonSortKeysTest.sortedJson(threeLines, JsonDialect.LINES, scope)

    @Test
    fun `JSON Lines sorts only the line a selection is inside`() {
        val inner = scopeOf(threeLines, "\"d\":1")
        assertEquals("{\"b\":1,\"a\":2}\n{\"c\":2,\"d\":1}\n{\"f\":1,\"e\":2}\n", linesResult(inner))
    }

    @Test
    fun `JSON Lines sorts every line a selection spans and no other`() {
        val scope = scopeOf(threeLines, "\"a\"", "\"d\"")
        assertEquals("{\"a\":2,\"b\":1}\n{\"c\":2,\"d\":1}\n{\"f\":1,\"e\":2}\n", linesResult(scope))
    }

    @Test
    fun `JSON Lines leaves the line a selection ends in front of`() {
        val scope = FormatScope(threeLines.indexOf("{\"d\""), threeLines.indexOf("{\"f\""))
        assertEquals("{\"b\":1,\"a\":2}\n{\"c\":2,\"d\":1}\n{\"f\":1,\"e\":2}\n", linesResult(scope))
    }

    @Test
    fun `JSON Lines counts a line a selection starts at the end of`() {
        val scope = FormatScope(threeLines.indexOf('\n'), threeLines.indexOf("\"c\""))
        assertEquals("{\"a\":2,\"b\":1}\n{\"c\":2,\"d\":1}\n{\"f\":1,\"e\":2}\n", linesResult(scope))
    }

    @Test
    fun `JSON Lines selection on a blank line changes nothing`() {
        val text = "{\"b\":1,\"a\":2}\n\n{\"d\":1,\"c\":2}"
        val blank = text.indexOf("\n\n") + 1
        assertEquals(FormatOutcome.Unchanged, SortKeys.json(text, JsonDialect.LINES, FormatScope(blank, blank + 1), 0))
    }

    @Test
    fun `a selection in a text that has no line changes nothing`() {
        assertEquals(FormatOutcome.Unchanged, SortKeys.json("\uFEFF", JsonDialect.LINES, FormatScope(0, 1), 0))
    }

    @Test
    fun `JSON Lines reports the first of several bad lines`() {
        val text = "{\"a\":1}\n{\"b\":}\n{\"c\":}\n"
        assertEquals(
            FormatOutcome.Refused("Line 2 has a syntax error."),
            SortKeys.json(text, JsonDialect.LINES, null, 0),
        )
    }

    @Test
    fun `JSON Lines without a selection replaces the whole text`() {
        val text = "\uFEFF{\"b\":1,\"a\":2}\n\n{\"d\":1,\"c\":2}\n"
        val outcome = SortKeys.json(text, JsonDialect.LINES, null, 0) as FormatOutcome.Changed
        assertEquals(0, outcome.start)
        assertEquals(text.length, outcome.end)
    }

    @Test
    fun `a JSON document without a selection replaces the whole text`() {
        val text = "\uFEFF{\"b\":1,\"a\":2}\n"
        val outcome = SortKeys.json(text, JsonDialect.JSONC, null, 0) as FormatOutcome.Changed
        assertEquals(0, outcome.start)
        assertEquals(text.length, outcome.end)
    }

    @Test
    fun `asks for a cancel at the start and then every 1024 tokens, lines or pieces`() {
        fun polls(run: (() -> Boolean) -> Unit): Int {
            var count = 0
            run {
                count++
                false
            }
            return count
        }
        val array = (1..3000).joinToString(",", "[", "]")
        val lines = (1..3000).joinToString("\n")
        val yaml = "- 1\n".repeat(3000)
        // 6002 tokens, END included: the start, then the check and the walk ask 5 times each
        assertEquals(11, polls { SortKeys.json(array, JsonDialect.JSONC, null, 0, it) })
        // 3000 lines: the start, the line loop at lines 1024 and 2048, the walk over 6000 tokens in all
        assertEquals(8, polls { SortKeys.json(lines, JsonDialect.LINES, null, 0, it) })
        // 3006 events: the start, then every 1024 events
        assertEquals(3, polls { SortKeys.yaml(yaml, null, 0, it) })
    }

    @Test
    fun `YAML does not take a collection key for the value that covers the selection`() {
        val text = "? {y: 1, x: 2}\n: {d: 1, c: 2}\nz: 1\n"
        assertEquals(
            "? {x: 2, y: 1}\n: {c: 2, d: 1}\nz: 1\n",
            YamlSortKeysTest.sortedYaml(text, scopeOf(text, "y: 1", "x: 2")),
        )
    }

    @Test
    fun `YAML replaces up to the trailing comment of the last member of the mapping`() {
        val text = "m:\n  q: 1\n  p: 2 # last\nz: 0\n"
        val outcome = SortKeys.yaml(text, scopeOf(text, "q: 1", "p: 2"), 0) as FormatOutcome.Changed
        assertEquals(text.indexOf("q: 1"), outcome.start)
        assertEquals(text.indexOf("\nz: 0"), outcome.end)
        assertEquals("p: 2 # last\n  q: 1", outcome.text)
    }

    @Test
    fun `a caret in the whitespace of a sorted selection stays in that whitespace`() {
        val text = "{\"k\": {  \"y\": 1, \"x\": 2}}"
        val inner = text.indexOf("{  ")
        val scope = scopeOf(text, "\"y\": 1", "\"x\": 2")
        val outcome = SortKeys.json(text, JsonDialect.JSONC, scope, inner + 1) as FormatOutcome.Changed
        assertEquals(inner, outcome.start)
        assertEquals("{  \"x\": 2, \"y\": 1}", outcome.text)
        assertEquals(inner + 1, outcome.caret)
    }

    @Test
    fun `a caret in blank lines outside the moved members stays in them`() {
        val text = "z: 1\nm:\n  b: 1\n\n  a: 2\n"
        val outcome = SortKeys.yaml(text, FormatScope(10, 22), 15) as FormatOutcome.Changed
        assertEquals(15, outcome.caret)
    }

    @Test
    fun `YAML sorts a text without a final line break when the selection reaches its end`() {
        val text = "b: 1\na: &x 2\nc: *x"
        assertEquals("a: &x 2\nb: 1\nc: *x", YamlSortKeysTest.sortedYaml(text, FormatScope(0, text.length)))
    }

    @Test
    fun `YAML takes a selection that reaches past the root mapping for the whole text`() {
        assertEquals("a: 2\nb: 1\n", YamlSortKeysTest.sortedYaml("b: 1\na: 2\n", FormatScope(0, 10)))
    }

    @Test
    fun `YAML replaces the whole flow mapping a selection covers`() {
        val text = "k: {b: 1, a: 2}\nz: 0\n"
        val outcome = SortKeys.yaml(text, scopeOf(text, "b: 1", "a: 2"), 0) as FormatOutcome.Changed
        assertEquals(text.indexOf('{'), outcome.start)
        assertEquals(text.indexOf('}') + 1, outcome.end)
        assertEquals("{a: 2, b: 1}", outcome.text)
    }

    @Test
    fun `YAML replaces the root mapping up to its last value`() {
        val text = "b: 1\na: 2\n"
        val outcome = SortKeys.yaml(text, FormatScope(0, text.length - 1), 0) as FormatOutcome.Changed
        assertEquals(0, outcome.start)
        assertEquals(text.indexOf("2") + 1, outcome.end)
    }

    @Test
    fun `YAML leaves a sorted selection alone while its siblings are unsorted`() {
        val text = "z: {b: 1, a: 2}\ny: {p: 1, q: 2}\n"
        assertEquals(FormatOutcome.Unchanged, SortKeys.yaml(text, scopeOf(text, "p: 1", "q: 2"), 0))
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

        @JvmStatic
        fun carets(): Stream<Arguments> =
            Stream.of(
                Arguments.of("inside a value", """{"b": 1, "a": 2|2}""", """{"a": 2|2, "b": 1}"""),
                Arguments.of("in a key", """{"b": 1, "a|b": 2}""", """{"a|b": 2, "b": 1}"""),
                Arguments.of("before a key", """{"b": 1, |"a": 2}""", """{|"a": 2, "b": 1}"""),
                Arguments.of("after the value of the first", """{"b": 1|, "a": 2}""", """{"a": 2, "b": 1|}"""),
                Arguments.of(
                    "in a trailing comment after the comma",
                    "{\"b\": 1, // c|d\n \"a\": 2}",
                    "{\"a\": 2,\n \"b\": 1 // c|d\n}",
                ),
                Arguments.of(
                    "in a comment of a member in the middle",
                    "{\"c\": 1, // k\n \"b\": 2, // x|y\n \"a\": 3}",
                    "{\"a\": 3,\n \"b\": 2, // x|y\n \"c\": 1 // k\n}",
                ),
                Arguments.of(
                    "right after a trailing comma",
                    """{"b": 1, "a": 2,|}""",
                    """{"a": 2,| "b": 1,}""",
                ),
                Arguments.of(
                    "right after the comma of a member that moves to the end",
                    """{"b": 1,| "a": 2}""",
                    """{"a": 2, "b": 1|}""",
                ),
                Arguments.of(
                    "in a line comment behind the comma",
                    "{\n\"b\": 1, // |note\n\"a\": 2\n}",
                    "{\n\"a\": 2,\n\"b\": 1 // |note\n}",
                ),
                Arguments.of("between the value and a comma", """{"b": 1 |, "a": 2}""", """{"a": 2, "b": 1 |}"""),
                Arguments.of(
                    "in a block comment before the comma",
                    """{"b": 1 /* |note */, "a": 2}""",
                    """{"a": 2, "b": 1 /* |note */}""",
                ),
                Arguments.of(
                    "in a member inside a moved member",
                    """{"b": {"y": 1, "x": 2|}, "a": 0}""",
                    """{"a": 0, "b": {"x": 2|, "y": 1}}""",
                ),
                Arguments.of(
                    "on a comment that stays between members of different length",
                    "{\n  \"zebra\": 1,\n\n  // lo|ose\n\n  \"alpha_long_key\": 2\n}",
                    "{\n  \"alpha_long_key\": 2,\n\n  // lo|ose\n\n  \"zebra\": 1\n}",
                ),
                Arguments.of(
                    "in the prefix stays where it is",
                    "{|\n  \"b\": 1,\n  \"a\": 2\n}",
                    "{|\n  \"a\": 2,\n  \"b\": 1\n}",
                ),
                Arguments.of("at the end", """{"b": 1, "a": 2}|""", """{"a": 2, "b": 1}|"""),
                Arguments.of("at the start", """|{"b": 1, "a": 2}""", """|{"a": 2, "b": 1}"""),
                Arguments.of(
                    "in an unmoved member of a moved container",
                    """{"a": 1, "c": 3|, "b": 2}""",
                    """{"a": 1, "b": 2, "c": 3|}""",
                ),
            )

        @JvmStatic
        fun yamlCarets(): Stream<Arguments> =
            Stream.of(
                Arguments.of("inside a value", "b: 1\na: 2|2\n", "a: 2|2\nb: 1\n"),
                Arguments.of("in a key", "b: 1\na|b: 2\n", "a|b: 2\nb: 1\n"),
                Arguments.of(
                    "in a comment above a member",
                    "# about b\nb: 1\n# about| a\na: 2\n",
                    "# about| a\na: 2\n# about b\nb: 1\n",
                ),
                Arguments.of("in a trailing comment", "b: 1 # o|ne\na: 2\n", "a: 2\nb: 1 # o|ne\n"),
                Arguments.of("in a flow member before its comma", "{b: 1|, a: 2}\n", "{a: 2, b: 1|}\n"),
                Arguments.of("in a nested member", "b:\n  y: 1\n  x: 2|\na: 0\n", "a: 0\nb:\n  x: 2|\n  y: 1\n"),
                Arguments.of("in a blank line stays in it", "b: 1\n|\na: 2\n", "a: 2\n|\nb: 1\n"),
                Arguments.of("at the end", "b: 1\na: 2\n|", "a: 2\nb: 1\n|"),
                Arguments.of("in leading blank lines stays at the start", "|\n\nb: 1\na: 2\n", "|\n\na: 2\nb: 1\n"),
                Arguments.of(
                    "on a comment that stays between members of different length",
                    "zebra: 1\n\n\n# lo|ose\n\nalpha_long_key: 2\n",
                    "alpha_long_key: 2\n\n\n# lo|ose\n\nzebra: 1\n",
                ),
                Arguments.of(
                    "on a comment deeper than the next key, behind a blank line",
                    "services:\n  web:\n    image: nginx\n\n    # TO|DO: add healthcheck\n  db:\n    image: postgres\n",
                    "services:\n  db:\n    image: postgres\n\n    # TO|DO: add healthcheck\n  web:\n    image: nginx\n",
                ),
                Arguments.of(
                    "in a blank line between members of different length",
                    "zebra: 1\n|\n\nalpha_long_key: 2\n",
                    "alpha_long_key: 2\n|\n\nzebra: 1\n",
                ),
            )
    }
}
