package dev.sluide.jsonyaml

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The first syntax error: its message and exact range, and what stays before it. */
class JsonSyntaxErrorsTest {
    companion object {
        private fun case(
            text: String,
            start: Int,
            end: Int,
            message: String,
        ): Arguments = Arguments.of(text, start, end, message)

        @JvmStatic
        fun errors(): Stream<Arguments> =
            Stream.of(
                case("{\"a\":1", 6, 6, "The object opened on line 1 is not closed."),
                case("{\"a\"", 4, 4, "The object opened on line 1 is not closed."),
                case("\n[1,\n[2", 7, 7, "The array opened on line 3 is not closed."),
                case("\"abc", 0, 4, "The string is not closed."),
                case("\"a\\", 0, 3, "The string is not closed."),
                case("\"a\\x\"", 2, 4, "Invalid escape \\x in a string."),
                case("\"a\\u12\"", 2, 4, "Invalid escape \\u in a string."),
                case("\"a\\u12", 2, 4, "Invalid escape \\u in a string."),
                case("\"a\\\n\"", 2, 4, "Invalid escape \\U+000A in a string."),
                case("\"a\\😀\"", 2, 5, "Invalid escape \\😀 in a string."),
                case("\"a\nb\"", 2, 3, "Control character U+000A must be escaped in a string."),
                case("\"a\u0000\"", 2, 3, "Control character U+0000 must be escaped in a string."),
                case("01", 0, 2, "Invalid number 01."),
                case("[-]", 1, 2, "Invalid number -."),
                case("1.", 0, 2, "Invalid number 1.."),
                case("1.e5", 0, 4, "Invalid number 1.e5."),
                case("1e", 0, 2, "Invalid number 1e."),
                case("1e+", 0, 3, "Invalid number 1e+."),
                case("-01", 0, 3, "Invalid number -01."),
                case("+1", 0, 1, "Expected a value, found '+'."),
                case("]", 0, 1, "Expected a value, found ']'."),
                case("[1,,2]", 3, 4, "Expected a value, found ','."),
                case("{\"a\":}", 5, 6, "Expected a value, found '}'."),
                case("[nul]", 1, 4, "Expected a value, found 'nul'."),
                case("[truex]", 1, 6, "Expected a value, found 'truex'."),
                case("[\u0000]", 1, 2, "Expected a value, found 'U+0000'."),
                case("[\uD800]", 1, 2, "Expected a value, found 'U+D800'."),
                case("[😀]", 1, 3, "Expected a value, found '😀'."),
                case("/", 0, 1, "Expected a value, found '/'."),
                case("{\"a\":1 \"b\":2}", 7, 10, "Expected ',' or '}' after the value of \"a\"."),
                case("{\"a\\u0062\":[1] 2}", 15, 16, "Expected ',' or '}' after the value of \"ab\"."),
                case("{\"a\" 1}", 5, 6, "Expected ':' after the key \"a\"."),
                case("{x:1}", 1, 2, "Expected a key (a string in double quotes), found 'x'."),
                case("{1:2}", 1, 2, "Expected a key (a string in double quotes), found '1'."),
                case("{\"a\":1,]", 7, 8, "Expected a key (a string in double quotes), found ']'."),
                case("{]", 1, 2, "Expected a key (a string in double quotes), found ']'."),
                case("[1 2]", 3, 4, "Expected ',' or ']' after the value."),
                case("[1 }", 3, 4, "Expected ',' or ']' after the value."),
                case("1 2", 2, 3, "Only one value is allowed; found more after the end."),
                case("{} ]", 3, 4, "Only one value is allowed; found more after the end."),
                case("/* x", 0, 4, "The comment is not closed."),
                case("/*", 0, 2, "The comment is not closed."),
                case("/* x *", 0, 6, "The comment is not closed."),
                case("[\u00a0]", 1, 2, "Expected a value, found 'U+00A0'."),
                case("[\u200b]", 1, 2, "Expected a value, found 'U+200B'."),
                case("[\ufeff]", 1, 2, "Expected a value, found 'U+FEFF'."),
                case("[\u2028]", 1, 2, "Expected a value, found 'U+2028'."),
                case("[']", 1, 2, "Expected a value, found \"'\"."),
                case("{\"a\\nb\" 1}", 8, 9, "Expected ':' after the key \"a\\nb\"."),
                case("{\"\\u0001\" 1}", 10, 11, "Expected ':' after the key \"\\u0001\"."),
                case("\"\\u000:\"", 1, 3, "Invalid escape \\u in a string."),
                case("\"\\u000g\"", 1, 3, "Invalid escape \\u in a string."),
                case("-.5", 0, 3, "Invalid number -.5."),
                case("-e5", 0, 3, "Invalid number -e5."),
                case("[ab{]", 1, 3, "Expected a value, found 'ab'."),
                case("[ab[]", 1, 3, "Expected a value, found 'ab'."),
                case("[ab:]", 1, 3, "Expected a value, found 'ab'."),
                case("\"a\\x1234\"", 2, 4, "Invalid escape \\x in a string."),
                case("\"a\\ b\"", 2, 4, "Invalid escape \\U+0020 in a string."),
                case("\"a\\\u001F\"", 2, 4, "Invalid escape \\U+001F in a string."),
                case("\"a\\u1234", 0, 8, "The string is not closed."),
                case("\"\\uZZZZ\"", 1, 3, "Invalid escape \\u in a string."),
                case("\"\\u12G4\"", 1, 3, "Invalid escape \\u in a string."),
                case("-", 0, 1, "Invalid number -."),
                case("/x", 0, 1, "Expected a value, found '/'."),
                case("/*/", 0, 3, "The comment is not closed."),
                case("[\u007f]", 1, 2, "Expected a value, found 'U+007F'."),
                case("[~]", 1, 2, "Expected a value, found '~'."),
                case("[xazAZ09_]", 1, 9, "Expected a value, found 'xazAZ09_'."),
                case("xyz", 0, 3, "Expected a value, found 'xyz'."),
                case("ab", 0, 2, "Expected a value, found 'ab'."),
                case("zy", 0, 2, "Expected a value, found 'zy'."),
                case("Ab", 0, 2, "Expected a value, found 'Ab'."),
                case("Zy", 0, 2, "Expected a value, found 'Zy'."),
                case("{\"a\":{} 1}", 8, 9, "Expected ',' or '}' after the value of \"a\"."),
                case("{\"a\":{\"x\":1} 1}", 13, 14, "Expected ',' or '}' after the value of \"a\"."),
                case("{\n\"a\":{}\n", 9, 9, "The object opened on line 1 is not closed."),
                case("{\n\"a\":{\"x\":1}\n", 14, 14, "The object opened on line 1 is not closed."),
                case("[\n[]\n", 5, 5, "The array opened on line 1 is not closed."),
                case("[\n[1]\n", 6, 6, "The array opened on line 1 is not closed."),
                case("{\"a\":", 5, 5, "The object opened on line 1 is not closed."),
                case("{\"a\":1,", 7, 7, "The object opened on line 1 is not closed."),
                case("{", 1, 1, "The object opened on line 1 is not closed."),
                case("[1,", 3, 3, "The array opened on line 1 is not closed."),
                case("[", 1, 1, "The array opened on line 1 is not closed."),
            )
    }

    private fun check(text: String) = JsonChecks.check(text, JsonDialect.STRICT)

    @ParameterizedTest
    @MethodSource("errors")
    fun `a syntax error is placed at its token with the message`(
        text: String,
        start: Int,
        end: Int,
        message: String,
    ) {
        val finding = check(text).single()
        assertEquals(Finding(start, end, FindingSeverity.ERROR, message, "syntax"), finding)
    }

    @Test
    fun `a leading byte order mark is skipped, offsets stay whole-text`() {
        assertEquals(
            listOf("duplicate-key@8-11"),
            JsonChecks.check("\uFEFF{\"a\":1,\"a\":2}", JsonDialect.STRICT).map {
                "${it.code}@${it.start}-${it.end}"
            },
        )
        assertEquals(emptyList(), JsonChecks.check("\uFEFF{\"a\":1}", JsonDialect.JSONC))
        assertEquals(emptyList(), check("\uFEFF"))
        assertEquals(
            Finding(7, 7, FindingSeverity.ERROR, "The object opened on line 1 is not closed.", "syntax"),
            check("\uFEFF{\"a\":1").single(),
        )
    }

    @Test
    fun `a byte order mark anywhere else is still an error`() {
        val finding = check("\uFEFF\uFEFF[]").single()
        assertEquals(Finding(1, 2, FindingSeverity.ERROR, "Expected a value, found 'U+FEFF'.", "syntax"), finding)
    }

    @Test
    fun `a long number is cut in the message`() {
        val number = "0" + "1".repeat(100)
        val message = check(number).single().message
        assertEquals("Invalid number 0" + "1".repeat(59) + "….", message)
    }

    @Test
    fun `a long key is cut in the message`() {
        val key = "k".repeat(70)
        val message = check("{\"$key\" 1}").single().message
        assertEquals("Expected ':' after the key \"" + "k".repeat(60) + "…\".", message)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  ", " \n\t\r\n", "// only a comment", "/* c */", "/* a */ // b\n"])
    fun `empty or comment-only text has no syntax error`(text: String) {
        assertEquals(emptyList(), JsonChecks.check(text, JsonDialect.JSONC))
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["0", "12", "-12", "1.5", "-0.5e10", "1e5", "1e+5", "1E-5", "1.5E+10", "\"\\u09af\\u0AF0\\u00FF\""],
    )
    fun `a lone value at the end of the text is valid`(text: String) {
        assertEquals(emptyList(), check(text))
    }

    @Test
    fun `an empty file has no findings in the strict dialect`() {
        assertEquals(emptyList(), check(""))
        assertEquals(emptyList(), check(" \n"))
    }

    @Test
    fun `findings before the error stay and the error comes last`() {
        val findings = check("{\"a\":1,\"a\":2 \"b\"")
        assertEquals(listOf("duplicate-key", "syntax"), findings.map { it.code })
        assertEquals(7, findings[0].start)
        assertEquals(13, findings[1].start)
    }

    @Test
    fun `only the first error is reported`() {
        assertEquals(1, check("[01, 02, ]]").size)
    }

    @Test
    fun `an error on a later line names that line for an open container`() {
        val text = "{\n  \"a\": [\n    1,\n    2"
        assertEquals("The array opened on line 2 is not closed.", check(text).single().message)
    }

    @Test
    fun `valid documents have no findings`() {
        val text = "{\"a\": [1, -2.5e+3, true, false, null, \"x\\u00e9\\n\\/\"], \"b\": {}, \"c\": []}"
        assertTrue(check(text).isEmpty())
    }
}
