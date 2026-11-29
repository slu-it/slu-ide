package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** Sort Keys for YAML: the members move as slices, everything between them stays. */
class YamlSortKeysTest {
    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("sorts")
    fun `sorts the keys and keeps the layout`(
        name: String,
        input: String,
        expected: String,
    ) {
        assertEquals(expected, sortedYaml(input))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("sorts")
    fun `every expected output holds the data of its input`(
        name: String,
        input: String,
        expected: String,
    ) {
        val data = YamlCanonical.of(input)?.result()
        assertNotNull(data)
        assertEquals(data, YamlCanonical.of(expected)?.result())
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("unchanged")
    fun `is unchanged when nothing has to move`(
        name: String,
        input: String,
    ) {
        assertEquals(FormatOutcome.Unchanged, SortKeys.yaml(input, null, 0))
    }

    companion object {
        fun sortedYaml(
            text: String,
            scope: FormatScope? = null,
            caret: Int = 0,
        ): String =
            when (val outcome = SortKeys.yaml(text, scope, caret)) {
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

        private fun row(
            name: String,
            input: String,
            expected: String,
        ) = Arguments.of(name, input, expected)

        @JvmStatic
        fun sorts(): Stream<Arguments> =
            Stream.of(
                row("block mapping", "b: 1\na: 2\n", "a: 2\nb: 1\n"),
                row("no final newline", "b: 1\na: 2", "a: 2\nb: 1"),
                row("CRLF", "b: 1\r\na: 2\r\n", "a: 2\r\nb: 1\r\n"),
                row("natural order", "a10: 1\na2: 2\n", "a2: 2\na10: 1\n"),
                row("duplicate keys keep their order", "b: 1\na: 2\nb: 3\n", "a: 2\nb: 1\nb: 3\n"),
                row("quoted keys", "\"b\": 1\n'a': 2\n", "'a': 2\n\"b\": 1\n"),
                row("anchored key moves with its anchor", "&k b: 1\na: 2\n", "a: 2\n&k b: 1\n"),
                row(
                    "nested mappings",
                    "b:\n  y: 1\n  x: 2\na: 3\n",
                    "a: 3\nb:\n  x: 2\n  y: 1\n",
                ),
                row(
                    "mappings in a sequence",
                    "- b: 1\n  a: 2\n- d: 1\n  c: 2\n",
                    "- a: 2\n  b: 1\n- c: 2\n  d: 1\n",
                ),
                row(
                    "a sequence under a key keeps its order",
                    "b:\n  - 2\n  - 1\na: x\n",
                    "a: x\nb:\n  - 2\n  - 1\n",
                ),
                row(
                    "a compact sequence under a key moves whole",
                    "b:\n- 1\n- 2\na: 2\n",
                    "a: 2\nb:\n- 1\n- 2\n",
                ),
                row(
                    "a member moves with the comments above it",
                    "# about b\nb: 1\n# about a\na: 2\n",
                    "# about a\na: 2\n# about b\nb: 1\n",
                ),
                row("a trailing comment moves with its member", "b: 1 # one\na: 2 # two\n", "a: 2 # two\nb: 1 # one\n"),
                row(
                    "a comment behind a blank line stays at the start",
                    "# header\n\nb: 1\na: 2\n",
                    "# header\n\na: 2\nb: 1\n",
                ),
                row(
                    "a comment above the first nested member moves with it",
                    "x:\n  # about q\n  q: 1\n  p: 2\n",
                    "x:\n  p: 2\n  # about q\n  q: 1\n",
                ),
                row("an own-line comment after the last member stays", "b: 1\na: 2\n# end\n", "a: 2\nb: 1\n# end\n"),
                row("blank lines stay between the same slots", "b: 1\n\na: 2\n", "a: 2\n\nb: 1\n"),
                row("the last member moves without its trailing blank lines", "b: 1\na: 2\n\n\n", "a: 2\nb: 1\n\n\n"),
                row(
                    "a block scalar moves whole",
                    "b: |\n  text\n  more\n\na: 1\n",
                    "a: 1\n\nb: |\n  text\n  more\n",
                ),
                row("a multi-line plain scalar moves whole", "b: one\n  two\na: 1\n", "a: 1\nb: one\n  two\n"),
                row("a flow mapping", "{b: 1, a: 2}\n", "{a: 2, b: 1}\n"),
                row(
                    "flow mappings inside flow and block",
                    "k: {b: 1, a: [x, {d: 1, c: 2}]}\n",
                    "k: {a: [x, {c: 2, d: 1}], b: 1}\n",
                ),
                row("a flow mapping keeps a trailing comma", "{b: 1, a: 2,}\n", "{a: 2, b: 1,}\n"),
                row(
                    "merge keys stay first",
                    "base: &base {z: 1}\nderived:\n  b: 1\n  <<: *base\n  a: 2\n",
                    "base: &base {z: 1}\nderived:\n  <<: *base\n  a: 2\n  b: 1\n",
                ),
                row(
                    "a merge key stays before a key that sorts lower",
                    "base: &base {z: 1}\nm:\n  0: x\n  <<: *base\n  a: 1\n",
                    "base: &base {z: 1}\nm:\n  <<: *base\n  0: x\n  a: 1\n",
                ),
                row(
                    "a quoted << is an ordinary key",
                    "m:\n  b: 1\n  \"<<\": 2\n  0: 3\n",
                    "m:\n  0: 3\n  \"<<\": 2\n  b: 1\n",
                ),
                row(
                    "merge keys keep their own order",
                    "x: &x {p: 1}\ny: &y {q: 1}\nz:\n  b: 1\n  <<: *y\n  <<: *x\n  a: 2\n",
                    "x: &x {p: 1}\ny: &y {q: 1}\nz:\n  <<: *y\n  <<: *x\n  a: 2\n  b: 1\n",
                ),
                row(
                    "a mapping with a non-scalar key keeps its order, its values are sorted",
                    "z: 1\n? [a]\n: {y: 1, x: 2}\n",
                    "z: 1\n? [a]\n: {x: 2, y: 1}\n",
                ),
                row(
                    "a mapping with an alias key keeps its order",
                    "k: &k b\n*k : {d: 1, c: 2}\na: 1\n",
                    "k: &k b\n*k : {c: 2, d: 1}\na: 1\n",
                ),
                row(
                    "an anchor that stays before its alias",
                    "c: &x 1\nb: 2\nd: *x\n",
                    "b: 2\nc: &x 1\nd: *x\n",
                ),
                row(
                    "every document of a multi-document file",
                    "b: 1\na: 2\n---\nd: 1\nc: 2\n",
                    "a: 2\nb: 1\n---\nc: 2\nd: 1\n",
                ),
                row(
                    "explicit keys",
                    "? b\n: 1\n? a\n: 2\n",
                    "? a\n: 2\n? b\n: 1\n",
                ),
                row(
                    "explicit keys in a sequence item",
                    "- ? b\n  : 1\n  ? a\n  : 2\n",
                    "- ? a\n  : 2\n  ? b\n  : 1\n",
                ),
                row(
                    "a plain scalar ending in a question mark is not an explicit key",
                    "q: why ?\nb: 1\na: 2\n",
                    "a: 2\nb: 1\nq: why ?\n",
                ),
                row(
                    "explicit keys in a flow mapping",
                    "{? b: 1, ? a: 2}\n",
                    "{? a: 2, ? b: 1}\n",
                ),
                row(
                    "explicit keys without a value",
                    "? b\n? a\n",
                    "? a\n? b\n",
                ),
                row(
                    "comments above the first nested member with CRLF",
                    "x:\r\n  # c\r\n  q: 1\r\n  p: 2\r\n",
                    "x:\r\n  p: 2\r\n  # c\r\n  q: 1\r\n",
                ),
                row(
                    "two comments above the first nested member",
                    "x:\n  # c1\n  # c2\n  q: 1\n  p: 2\n",
                    "x:\n  p: 2\n  # c1\n  # c2\n  q: 1\n",
                ),
                row(
                    "a comment behind a blank line above the first nested member stays",
                    "x:\n  # c\n\n  q: 1\n  p: 2\n",
                    "x:\n  # c\n\n  p: 2\n  q: 1\n",
                ),
                row(
                    "a comment above a sequence dash is not above its first member",
                    "# top\n- q: 1\n  p: 2\n",
                    "# top\n- p: 2\n  q: 1\n",
                ),
                row(
                    "a comment on the line of the document marker stays",
                    "--- # doc\nb: 1\na: 2\n",
                    "--- # doc\na: 2\nb: 1\n",
                ),
                row(
                    "a flow mapping over several lines with comments",
                    "{\n  b: 1, # one\n  # about a\n  a: 2\n}\n",
                    "{\n  # about a\n  a: 2,\n  b: 1 # one\n}\n",
                ),
                row(
                    "a flow line comment that moves to the end does not swallow the brace",
                    "{b: 1, # c\n a: 2}\n",
                    "{a: 2,\n b: 1 # c\n}\n",
                ),
                row(
                    "trailing spaces of a block scalar line stay",
                    "b: |\n  text  \n\na: 1\n",
                    "a: 1\n\nb: |\n  text  \n",
                ),
                row(
                    "a folded block scalar",
                    "b: >-\n  fold\n  more\na: 1\n",
                    "a: 1\nb: >-\n  fold\n  more\n",
                ),
                row(
                    "a keep-chomped block scalar keeps its trailing blank lines",
                    "b: |+\n  text\n\na: 1\n",
                    "a: 1\nb: |+\n  text\n\n",
                ),
                row(
                    "a keep-chomped block scalar in the middle",
                    "c: 1\nb: >+\n  text\n\n\na: 1\n",
                    "a: 1\nb: >+\n  text\n\n\nc: 1\n",
                ),
                row(
                    "a keep-chomped block scalar without a blank line",
                    "b: |+\n  text\na: 1\n",
                    "a: 1\nb: |+\n  text\n",
                ),
                row(
                    "a keep-chomped block scalar with CRLF",
                    "b: |+\r\n  text\r\n\r\na: 1\r\n",
                    "a: 1\r\nb: |+\r\n  text\r\n\r\n",
                ),
                row(
                    "an empty block scalar",
                    "b: |\n\na: 1\n",
                    "a: 1\n\nb: |\n",
                ),
                row(
                    "empty values",
                    "b:\na:\n",
                    "a:\nb:\n",
                ),
                row(
                    "an empty value with a comment",
                    "b: # note\na:\n",
                    "a:\nb: # note\n",
                ),
                row(
                    "an empty value in a flow mapping",
                    "{b: , a: 1}\n",
                    "{a: 1, b: }\n",
                ),
                row(
                    "a multi-line quoted scalar moves whole",
                    "b: \"one\n  two\"\na: 1\n",
                    "a: 1\nb: \"one\n  two\"\n",
                ),
                row(
                    "several nested groups in one value",
                    "b:\n  - {y: 1, x: 2}\n  - {d: 1, c: 2}\na: 1\n",
                    "a: 1\nb:\n  - {x: 2, y: 1}\n  - {c: 2, d: 1}\n",
                ),
                row(
                    "groups in a collection key and its value",
                    "? {y: 1, x: 2}\n: {d: 1, c: 2}\nz: 1\n",
                    "? {x: 2, y: 1}\n: {c: 2, d: 1}\nz: 1\n",
                ),
                row(
                    "an ordered mapping with sorted groups in two members",
                    "a:\n  - {y: 1, x: 2}\nb:\n  - {d: 1, c: 2}\n",
                    "a:\n  - {x: 2, y: 1}\nb:\n  - {c: 2, d: 1}\n",
                ),
                row(
                    "an explicit key without a value before a blank line",
                    "? b\n\n? a\n",
                    "? a\n\n? b\n",
                ),
                row(
                    "an explicit key without a value and a trailing comment",
                    "? b # c\n\n? a\n",
                    "? a\n\n? b # c\n",
                ),
                row(
                    "an empty value before the comment of the next key",
                    "b:\n# own\na:\n",
                    "# own\na:\nb:\n",
                ),
                row(
                    "a tagged << is an ordinary key",
                    "m:\n  b: 1\n  !!str <<: 2\n  0: 3\n",
                    "m:\n  0: 3\n  !!str <<: 2\n  b: 1\n",
                ),
                row(
                    "a comment deeper than the next key trails the member above it",
                    "spec:\n  replicas: 1\n  # image: old\nmetadata:\n  name: x\n",
                    "metadata:\n  name: x\nspec:\n  replicas: 1\n  # image: old\n",
                ),
                row(
                    "a comment at the end of a nested block trails its member",
                    "b:\n  x: 1\n  # end of b\na: 2\n",
                    "a: 2\nb:\n  x: 1\n  # end of b\n",
                ),
                row(
                    "a comment deeper than the first key stays at the start",
                    "m:\n    # about b\n  b: 1\n  a: 2\n",
                    "m:\n    # about b\n  a: 2\n  b: 1\n",
                ),
                row(
                    "a comment shallower than the key below it stays in place",
                    "m:\n  b: 1\n# c\n  a: 2\n",
                    "m:\n  a: 2\n# c\n  b: 1\n",
                ),
                row(
                    "a flow member whose comment is deeper than the next key",
                    "{\n  b: 1,\n    # deeper\n  a: 2\n}\n",
                    "{\n  a: 2,\n  b: 1\n    # deeper\n}\n",
                ),
                row(
                    "a comment above the first member of a flow mapping moves with it",
                    "{\n  # about b\n  b: 1,\n  a: 2\n}\n",
                    "{\n  a: 2,\n  # about b\n  b: 1\n}\n",
                ),
                row(
                    "a comment at the column of a key that follows a dash is not above that key",
                    "  # c\n- b: 1\n  a: 2\n",
                    "  # c\n- a: 2\n  b: 1\n",
                ),
                row(
                    "a recursive alias sorts without changing the data",
                    "q: &x\n  b: *x\n  a: 1\n",
                    "q: &x\n  a: 1\n  b: *x\n",
                ),
                row(
                    "a collection that is not recursive stays checkable after a recursive one",
                    "q: &x\n  b: *x\n  a: 1\nr: &y [1]\ns: *y\n0: 0\n",
                    "0: 0\nq: &x\n  a: 1\n  b: *x\nr: &y [1]\ns: *y\n",
                ),
                row(
                    "eight deeper comments in a row trail the member above",
                    "b: 1\n" + "  # c\n".repeat(8) + "a: 2\n",
                    "a: 2\nb: 1\n" + "  # c\n".repeat(8),
                ),
                row(
                    "a deeper comment behind a blank line stays in the gap",
                    "b: 1\n\n  # c\na: 2\n",
                    "a: 2\n\n  # c\nb: 1\n",
                ),
                row(
                    "directives and document markers stay",
                    "%YAML 1.2\n---\nb: 1\na: 2\n...\n",
                    "%YAML 1.2\n---\na: 2\nb: 1\n...\n",
                ),
            )

        @JvmStatic
        fun unchanged(): Stream<Arguments> =
            Stream.of(
                Arguments.of("sorted", "a: 1\nB: 2\nc:\n  x: 1\n  y: 2\n"),
                Arguments.of("empty text", ""),
                Arguments.of("blank text", " \n\n"),
                Arguments.of("only a comment", "# nothing\n"),
                Arguments.of("a scalar", "hello\n"),
                Arguments.of("a sequence", "- b\n- a\n"),
                Arguments.of("a flow sequence", "[b, a]\n"),
                Arguments.of("one member", "a: 1\n"),
                Arguments.of("a collection key among sorted-looking keys", "z: 1\n? [a]\n: 2\nb: 3\n"),
                Arguments.of("empty documents", "---\n---\n"),
                Arguments.of("non-scalar keys that are in order", "? [b]\n: 1\n? [a]\n: 2\n"),
            )
    }
}
