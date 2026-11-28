package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Which value a selection widens to, the base indentation of a scoped reformat, and where the caret goes. */
class JsonFormatScopeAndCaretTest {
    private val indent = FormatIndent(false, 2)

    private fun reformat(
        text: String,
        scope: FormatScope?,
        caret: Int = 0,
    ) = JsonFormat.reformat(text, JsonDialect.JSONC, indent, scope, caret)

    private fun minify(
        text: String,
        scope: FormatScope?,
        caret: Int = 0,
    ) = JsonFormat.minify(text, JsonDialect.JSONC, scope, caret)

    private val nested = "{\"a\":[1,2],\"b\":{\"c\":3}}"

    @Test
    fun `a selection inside a nested value gives the smallest value around it`() {
        val comma = nested.indexOf(',')
        assertEquals(
            FormatOutcome.Changed(5, 10, "[\n  1,\n  2\n]", 0),
            reformat(nested, FormatScope(comma, comma + 1)),
        )
    }

    @Test
    fun `a selection inside a string value gives the string`() {
        val text = "[ \"a b\" , 2 ]"
        assertEquals(FormatOutcome.Unchanged, reformat(text, FormatScope(4, 5)))
    }

    @Test
    fun `a selection of a member's value gives that value`() {
        val text = "{\"a\": [ 1,2 ], \"b\": 1}"
        assertEquals(
            FormatOutcome.Changed(6, 13, "[\n  1,\n  2\n]", 0),
            reformat(text, FormatScope(text.indexOf('['), text.indexOf(']') + 1)),
        )
    }

    @Test
    fun `a selection spanning two members gives their container`() {
        val from = nested.indexOf("\"a\"")
        val to = nested.indexOf("\"c\"") + 1
        val outcome = reformat(nested, FormatScope(from, to)) as FormatOutcome.Changed
        assertEquals(0, outcome.start)
        assertEquals(nested.length, outcome.end)
        assertEquals("{\n  \"a\": [\n    1,\n    2\n  ],\n  \"b\": {\n    \"c\": 3\n  }\n}", outcome.text)
    }

    @Test
    fun `a selection touching a key gives the object that holds it`() {
        val key = nested.indexOf("\"c\"")
        assertEquals(
            FormatOutcome.Changed(15, 22, "{\n  \"c\": 3\n}", 0),
            reformat(nested, FormatScope(key, key + 3)),
        )
    }

    @Test
    fun `a selection of a key and its value gives the object`() {
        val text = "{\"a\":1}"
        assertEquals(
            FormatOutcome.Changed(0, 7, "{\n  \"a\": 1\n}", 0),
            reformat(text, FormatScope(1, 6)),
        )
    }

    @Test
    fun `a selection reaching outside the root value gives the whole document`() {
        val text = "  [1,2]  "
        assertEquals(
            FormatOutcome.Changed(0, 9, "[\n  1,\n  2\n]", 0),
            reformat(text, FormatScope(0, text.length)),
        )
    }

    @Test
    fun `an empty selection formats the whole document`() {
        val text = "[1,2]"
        assertEquals(
            FormatOutcome.Changed(0, 5, "[\n  1,\n  2\n]", 0),
            reformat(text, FormatScope(3, 3)),
        )
    }

    @Test
    fun `a selection past the end of the text is clamped`() {
        val text = "[1,2]"
        assertEquals(
            FormatOutcome.Changed(0, 5, "[\n  1,\n  2\n]", 0),
            reformat(text, FormatScope(-5, 99)),
        )
    }

    @Test
    fun `a scoped value takes the indentation of its line as the base`() {
        val text = "{\n    \"k\": [1,2]\n}"
        val comma = text.indexOf(',')
        assertEquals(
            FormatOutcome.Changed(11, 16, "[\n      1,\n      2\n    ]", 0),
            reformat(text, FormatScope(comma, comma + 1)),
        )
    }

    @Test
    fun `a scoped value takes the tab indentation of its line as the base`() {
        val text = "{\n\t\"k\": [1,2]\n}"
        val comma = text.indexOf(',')
        val outcome =
            JsonFormat.reformat(
                text,
                JsonDialect.JSONC,
                FormatIndent(true, 4),
                FormatScope(comma, comma + 1),
                0,
            )
        assertEquals(FormatOutcome.Changed(8, 13, "[\n\t\t1,\n\t\t2\n\t]", 0), outcome)
    }

    @Test
    fun `a scoped reformat does not touch the final newline`() {
        val text = "{\"a\":[1,2]}\n"
        val outcome = reformat(text, FormatScope(5, 6)) as FormatOutcome.Changed
        assertEquals(FormatOutcome.Changed(5, 10, "[\n  1,\n  2\n]", 0), outcome)
    }

    @Test
    fun `a scoped value with an inner comment keeps it`() {
        val text = "{\"a\":[1, // c\n2]}"
        val comma = text.indexOf(',')
        assertEquals(
            FormatOutcome.Changed(5, 16, "[\n  1, // c\n  2\n]", 0),
            reformat(text, FormatScope(comma, comma + 1)),
        )
    }

    @Test
    fun `still refuses invalid text when a scope is given`() {
        assertEquals(
            FormatOutcome.Refused("Line 2 has a syntax error."),
            reformat("[1]\n[2", FormatScope(0, 1)),
        )
    }

    @Test
    fun `minify with a scope compacts the covering value in place`() {
        val text = "{ \"a\": [ 1 , 2 ], \"b\": [ 3 ] }"
        val comma = text.indexOf(',')
        assertEquals(
            FormatOutcome.Changed(7, 16, "[1,2]", 0),
            minify(text, FormatScope(comma, comma + 1)),
        )
    }

    @Test
    fun `the caret stays on the same token`() {
        // "[" is one significant character before the 1, so the caret goes before the 1 in "[\n  1,\n  2\n]"
        assertEquals(
            FormatOutcome.Changed(0, 5, "[\n  1,\n  2\n]", 4),
            reformat("[1,2]", null, caret = 1),
        )
    }

    @Test
    fun `the caret stays on the same character inside a string`() {
        val text = "{\"a\":\"hello world\"}"
        val outcome = reformat(text, null, caret = text.indexOf("lo world")) as FormatOutcome.Changed
        assertEquals(outcome.text.indexOf("lo world"), outcome.caret)
    }

    @Test
    fun `a caret inside a string keeps its offset in the string`() {
        val text = "{\"a\":\"hello world\"}"
        val outcome = reformat(text, null, caret = text.indexOf(" world")) as FormatOutcome.Changed
        assertEquals(outcome.text.indexOf(" world"), outcome.caret)
        val spaced = "{\"a\":\"hello  world\"}"
        val second = reformat(spaced, null, caret = spaced.indexOf(" world")) as FormatOutcome.Changed
        assertEquals(second.text.indexOf(" world"), second.caret)
    }

    @Test
    fun `a caret inside a comment keeps its offset in the comment`() {
        val text = "[1, /* a  b */ 2, // c  d\n3]"
        for (needle in listOf("  b", " d")) {
            val outcome = reformat(text, null, caret = text.indexOf(needle)) as FormatOutcome.Changed
            assertEquals(outcome.text.indexOf(needle), outcome.caret, needle)
        }
    }

    @Test
    fun `minify keeps a caret inside a string at its offset`() {
        val text = "[ \"a b\" , 1 ]"
        assertEquals(
            FormatOutcome.Changed(0, text.length, "[\"a b\",1]", 3),
            minify(text, null, caret = text.indexOf(" b")),
        )
    }

    @Test
    fun `a caret in whitespace goes to the start of the next token`() {
        val outcome = reformat("[1,   2]", null, caret = 4) as FormatOutcome.Changed
        assertEquals(outcome.text.indexOf('2'), outcome.caret)
    }

    @Test
    fun `a caret after the last token goes to the end of the replaced text`() {
        val outcome = reformat("[1,2]\n", null, caret = 5) as FormatOutcome.Changed
        assertEquals(outcome.text.length, outcome.caret)
    }

    @Test
    fun `a caret on a comment stays on it`() {
        val text = "[1, // note\n2]"
        val outcome = reformat(text, null, caret = text.indexOf("note")) as FormatOutcome.Changed
        assertEquals(outcome.text.indexOf("note"), outcome.caret)
    }

    @Test
    fun `a caret after the scope moves by the length difference`() {
        val text = "{\"a\":[1,2],\"b\":1}"
        // the array grows from 5 to 12 characters
        assertEquals(
            FormatOutcome.Changed(5, 10, "[\n  1,\n  2\n]", 24),
            reformat(text, FormatScope(5, 6), caret = text.length),
        )
    }

    @Test
    fun `a caret before the scope stays`() {
        val text = "{\"a\":[1,2],\"b\":1}"
        assertEquals(
            FormatOutcome.Changed(5, 10, "[\n  1,\n  2\n]", 2),
            reformat(text, FormatScope(5, 6), caret = 2),
        )
    }

    @Test
    fun `a caret at the end of the scope maps inside the replaced text`() {
        val text = "{\"a\":[1,2],\"b\":1}"
        val outcome = reformat(text, FormatScope(5, 6), caret = 10) as FormatOutcome.Changed
        assertEquals(5 + outcome.text.length, outcome.caret)
    }

    @Test
    fun `a caret outside the text is clamped`() {
        assertEquals(
            FormatOutcome.Changed(0, 5, "[\n  1,\n  2\n]", 12),
            reformat("[1,2]", null, caret = 99),
        )
        assertEquals(
            FormatOutcome.Changed(0, 7, "[\n  1,\n  2\n]", 0),
            reformat("[1,  2]", FormatScope(0, 99), caret = -3),
        )
    }

    @Test
    fun `minify keeps the caret on the same token`() {
        val text = "[ 1 , 2 ]"
        assertEquals(FormatOutcome.Changed(0, 9, "[1,2]", 3), minify(text, null, caret = text.indexOf('2')))
    }

    @Test
    fun `a caret inside a dropped comment goes to where the comment was`() {
        val text = "[1, /* hello */ 2]"
        assertEquals(
            FormatOutcome.Changed(0, text.length, "[1,2]", 3),
            minify(text, null, caret = text.indexOf("hello")),
        )
    }

    @Test
    fun `comments before the caret do not count in minify`() {
        val text = "[1, // c\n2]"
        assertEquals(FormatOutcome.Changed(0, text.length, "[1,2]", 3), minify(text, null, caret = text.indexOf('2')))
    }

    @Test
    fun `a caret behind a dropped trailing comma lands on the closing bracket`() {
        val text = "[1,2,]"
        assertEquals(FormatOutcome.Changed(0, 6, "[1,2]", 4), minify(text, null, caret = 5))
    }

    @Test
    fun `a caret on a JSON Lines token stays on it`() {
        val text = "[1]\n[ 2 , 3 ]\n"
        val outcome = JsonFormat.minify(text, JsonDialect.LINES, null, text.indexOf('3')) as FormatOutcome.Changed
        assertEquals(outcome.text.indexOf('3'), outcome.caret)
    }
}
