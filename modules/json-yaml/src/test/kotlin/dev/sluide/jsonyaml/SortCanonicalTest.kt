package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** What the JSON and YAML canonical forms of the Sort Keys re-check ignore and what they tell apart. */
class SortCanonicalTest {
    private fun json(
        text: String,
        dialect: JsonDialect = JsonDialect.JSONC,
    ) = JsonSortCanonical.of(text, dialect).hash

    private fun yaml(text: String) = YamlCanonical.of(text)?.result()

    @Test
    fun `JSON ignores the order of keys, comments, whitespace, trailing commas and a byte order mark`() {
        val data = json("""{"a": 1, "b": [1, {"c": null, "d": true}]}""")
        assertNotNull(data)
        assertEquals(data, json("""{"b": [1, {"d": true, "c": null}], "a": 1}"""))
        assertEquals(data, json("{ \"a\" : 1 /* c */, \"b\":[1,{\"c\":null,\"d\":true,},], // x\n}"))
        assertEquals(data, json("\uFEFF" + """{"a": 1, "b": [1, {"c": null, "d": true}]}"""))
    }

    @ParameterizedTest(name = "[{index}] {0} differs from {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{"a": 1}|{"a": 2}""",
            """{"a": 1}|{"b": 1}""",
            """{"a": 1}|{"a": "1"}""",
            """{"a": "a"}|{"a": a}""",
            """{"a": 1}|["a", 1]""",
            """{"a": 1, "b": 2}|{"a": 2, "b": 1}""",
            """[1, 2]|[2, 1]""",
            """[1]|[[1]]""",
            """{"a": {"b": 1}}|{"a": 1, "b": 1}""",
            """{"a": 1}|{"a": 1, "a": 1}""",
            """{"1": "a"}|{"a": 1}""",
            """{"a": true}|{"a": false}""",
        ],
    )
    fun `JSON tells data apart`(
        first: String,
        second: String,
    ) {
        assertNotEquals(json(first), json(second))
        assertNotNull(json(first))
    }

    @Test
    fun `JSON that does not parse has no canonical form`() {
        assertNull(json("""{"a": }"""))
        assertNull(json("""{"a": 1"""))
        assertNull(json("{}\n{}", JsonDialect.JSONC))
    }

    @Test
    fun `JSON Lines reads each non-blank line as a value in order`() {
        val data = json("{\"a\":1}\n\n   \n[2]\n", JsonDialect.LINES)
        assertNotNull(data)
        assertEquals(data, json("{\"a\":1}\r\n[2]", JsonDialect.LINES))
        assertNotEquals(data, json("[2]\n{\"a\":1}\n", JsonDialect.LINES))
        assertNotEquals(data, json("{\"a\":1}\n", JsonDialect.LINES))
        assertNull(json("{\"a\":1}\n{\"a\":\n[2]\n", JsonDialect.LINES))
        assertEquals(json("[1]", JsonDialect.LINES), json("\uFEFF[1]", JsonDialect.LINES))
        assertNull(json("[1]\n[2] [3]\n", JsonDialect.LINES))
    }

    @Test
    fun `YAML ignores the order of keys and comments`() {
        val data = yaml("# c\na: 1\nb: [x, {y: 2, z: 3}] # t\n")
        assertNotNull(data)
        assertEquals(data, yaml("b: [x, {z: 3, y: 2}]\na: 1\n"))
        assertEquals(yaml("a: 1\n"), yaml("---\na: 1\n...\n"))
    }

    @ParameterizedTest(name = "[{index}] {0} differs from {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "a: 1|a: 2",
            "a: 1|b: 1",
            "a: 1|a: '1'",
            "a: 1|a: \"1\"",
            "a: [1]|a:\\n  - 1",
            "a: {b: 1}|a:\\n  b: 1",
            "a: 1|a: !!str 1",
            "a: &x 1|a: &y 1",
            "a: &x 1|a: 1",
            "a: &x [1]|a: [1]",
            "a: &x {b: 1}|a: {b: 1}",
            "a: !!set {b}|a: {b}",
            "a: !!seq [1]|a: [1]",
            "a: [1, 2]|a: [2, 1]",
            "a: 1\\nb: 1|a: 1",
            "q: &x\\n  r: &y\\n    b: *x|q: &x\\n  r: &y\\n    b: *y",
            "a: &x\\n  b: &y\\n    c: &z\\n      d: *x|a: &x\\n  b: &y\\n    c: &z\\n      d: *y",
            "a: &x\\n  b: &y\\n    c: &z\\n      d: *y|a: &x\\n  b: &y\\n    c: &z\\n      d: *z",
            "a: &x\\n  b: &y\\n    c: &z\\n      d: *x|a: &x\\n  b: &y\\n    c: &z\\n      d: *z",
            "a: &x 1\\nb: *x|a: &x 1\\nb: 1",
            "a: &x 1\\nb: &y 2\\nc: *x|a: &x 1\\nb: &y 2\\nc: *y",
            "a: 1|---\\na: 1\\n---\\na: 1",
            "%YAML 1.1\\n---\\na: 1|---\\na: 1",
            "%TAG !e! tag:e,2000:\\n---\\na: !e!x 1|---\\na: !x 1",
            "a: 1\\n---\\nb: 2|b: 2\\n---\\na: 1",
        ],
    )
    fun `YAML tells data apart`(
        first: String,
        second: String,
    ) {
        val a = yaml(first.replace("\\n", "\n"))
        assertNotNull(a)
        assertNotEquals(a, yaml(second.replace("\\n", "\n")))
    }

    @Test
    fun `YAML that does not parse has no canonical form`() {
        assertNull(YamlCanonical.of("a: [1\nb: 2\n"))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @CsvSource(
        delimiter = '|',
        value = [
            "an alias without an anchor|a: *x|x",
            "an alias before its anchor|b: *x\\na: &x 1|x",
            "an anchor on a scalar|a: &x 1\\nb: *x|",
            "an anchor on a sequence|a: &x [1]\\nb: *x|",
            "an anchor on a mapping|a: &x {c: 1}\\nb: *x|",
            "an anchor on a block mapping|a: &x\\n  c: 1\\nb: *x|",
            "an anchor on a block sequence|a: &x\\n  - 1\\nb: *x|",
            "an anchor of another document|a: &x 1\\n---\\nb: *x|x",
            "the same undefined alias twice|a: *x\\nb: *x|x,x",
            "two different ones|a: *y\\nb: *x|y,x",
        ],
    )
    fun `YAML lists the aliases that no anchor of their document precedes`(
        name: String,
        text: String,
        undefined: String?,
    ) {
        val canonical = YamlCanonical.of(text.replace("\\n", "\n"))
        assertNotNull(canonical)
        assertEquals(undefined.orEmpty().split(',').filter { it.isNotEmpty() }, canonical?.undefinedAliases)
    }

    @Test
    fun `YAML reads an alias as a leaf and never expands it`() {
        val text =
            buildString {
                append("a: &a [x, x, x, x, x, x, x, x, x]\n")
                for ((previous, name) in "abcdefghijklmnopqrstuvwxyz".zipWithNext()) {
                    append("$name: &$name [${List(9) { "*$previous" }.joinToString(", ")}]\n")
                }
            }
        assertTrue(yaml(text) != null)
    }

    @Test
    fun `YAML asks for a cancel every 1024 events and says it stopped`() {
        val text = List(1500) { "- $it\n" }.joinToString("")
        var polls = 0
        val whole =
            YamlCanonical.of(text) {
                polls++
                false
            }
        // 1500 items and the stream, document and sequence events: 1503 events give one poll
        assertEquals(1, polls)
        assertEquals(false, whole?.stopped)
        val stopped = YamlCanonical.of(text) { true }
        assertEquals(true, stopped?.stopped)
    }

    @Test
    fun `JSON fingerprints texts of more than 1024 tokens and stops at a cancel`() {
        val big = (1..3000).joinToString(",", "[", "]")
        assertNotNull(json(big))
        val stopped = JsonSortCanonical.of(big, JsonDialect.JSONC) { true }
        assertEquals(true, stopped.stopped)
        assertNull(stopped.hash)
        val lines = "$big\n$big\n"
        assertNotNull(json(lines, JsonDialect.LINES))
        val linesStopped = JsonSortCanonical.of(lines, JsonDialect.LINES) { true }
        assertEquals(true, linesStopped.stopped)
        assertNull(linesStopped.hash)
    }

    @Test
    fun `YAML fingerprints texts of more than 1024 events`() {
        assertNotNull(yaml("- 1\n".repeat(3000)))
        assertEquals(false, YamlCanonical.of("- 1\n".repeat(3000))?.stopped)
    }
}
