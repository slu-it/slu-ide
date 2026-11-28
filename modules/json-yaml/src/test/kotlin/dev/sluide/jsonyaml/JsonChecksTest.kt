package dev.sluide.jsonyaml

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The checks on valid text, per dialect. */
class JsonChecksTest {
    private fun check(
        text: String,
        dialect: JsonDialect = JsonDialect.STRICT,
    ) = JsonChecks.check(text, dialect)

    private fun List<Finding>.where() = map { "${it.code}@${it.start}-${it.end}" }

    @Test
    fun `a repeated key is marked at every occurrence after the first`() {
        val findings = check("{\"a\":1,\"a\":2,\"a\":3}")
        assertEquals(listOf("duplicate-key@7-10", "duplicate-key@13-16"), findings.where())
        assertEquals(FindingSeverity.WARNING, findings[0].severity)
        assertEquals("Duplicate key \"a\": most readers keep only the last value.", findings[0].message)
        assertEquals(emptyList(), findings[0].fixes)
    }

    @Test
    fun `a key repeated inside a nested object is marked`() {
        assertEquals(listOf("duplicate-key@12-15"), check("{\"a\":{\"b\":1,\"b\":2}}").where())
    }

    @Test
    fun `the same key in sibling objects or at different levels is not a duplicate`() {
        assertEquals(emptyList(), check("[{\"a\":1},{\"a\":2}]").where())
        assertEquals(emptyList(), check("{\"a\":{\"a\":{\"a\":1}}}").where())
        assertEquals(emptyList(), check("{\"a\":1,\"b\":2}").where())
    }

    @Test
    fun `an object after a nested object keeps its own keys`() {
        assertEquals(listOf("duplicate-key@19-22"), check("{\"a\":{\"a\":1},\"b\":1,\"a\":2}").where())
    }

    @Test
    fun `keys after a closed nested object belong to the outer object again`() {
        assertEquals(listOf("duplicate-key@8-11"), check("{\"a\":{},\"a\":1}").where())
        assertEquals(listOf("duplicate-key@13-16"), check("{\"a\":{\"x\":1},\"a\":2}").where())
        assertEquals(emptyList(), check("{\"a\":{\"x\":1},\"x\":2}").where())
        assertEquals(emptyList(), check("{\"a\":{},\"x\":1}").where())
    }

    @Test
    fun `an escaped key equals the same key spelled out`() {
        assertEquals(listOf("duplicate-key@7-15"), check("{\"a\":1,\"\\u0061\":2}").where())
        assertEquals(listOf("duplicate-key@9-15"), check("{\"a/b\":1,\"a\\/b\":2}").where())
    }

    @Test
    fun `escapes decode to the right characters in key comparison`() {
        val same = "{\"\\\"\\\\\\b\\f\\n\\r\\t\":1,\"\\u0022\\u005c\\u0008\\u000c\\u000a\\u000d\\u0009\":2}"
        assertEquals(1, check(same).size)
        assertEquals(emptyList(), check("{\"\\n\":1,\"\\r\":2,\"\\t\":3,\"\\b\":4,\"\\f\":5}").where())
    }

    @ParameterizedTest
    @CsvSource(
        "\\n,\\n",
        "\\r,\\r",
        "\\t,\\t",
        "\\b,\\b",
        "\\f,\\f",
        "\\u0001,\\u0001",
        "\\u001f,\\u001f",
        "\\u007f,\\u007f",
        "a b,a b",
        "\\u0020x,' x'",
    )
    fun `control characters of a decoded key show as escapes in the message`(
        key: String,
        shown: String,
    ) {
        val message = check("{\"$key\":1,\"$key\":2}").single().message
        assertEquals("Duplicate key \"${shown.trim('\'')}\": most readers keep only the last value.", message)
    }

    @Test
    fun `a long duplicate key is cut in the message`() {
        val key = "x".repeat(61)
        val message = check("{\"$key\":1,\"$key\":2}").single().message
        assertEquals("Duplicate key \"" + "x".repeat(60) + "…\": most readers keep only the last value.", message)
        val exact = "y".repeat(60)
        assertEquals(
            "Duplicate key \"$exact\": most readers keep only the last value.",
            check("{\"$exact\":1,\"$exact\":2}").single().message,
        )
    }

    @ParameterizedTest
    @CsvSource(
        "12345678901234567890,12345678901234567000",
        "-12345678901234567890,-12345678901234567000",
        "9007199254740993,9007199254740992",
        "-9007199254740993,-9007199254740992",
        "100000000000000000001,100000000000000000000",
    )
    fun `an integer a double cannot hold is warned about`(
        number: String,
        reads: String,
    ) {
        val finding = check("[$number]").single()
        assertEquals("big-integer", finding.code)
        assertEquals(FindingSeverity.WARNING, finding.severity)
        assertEquals(1, finding.start)
        assertEquals(1 + number.length, finding.end)
        assertEquals("$number is beyond 2^53: JavaScript reads it as $reads.", finding.message)
    }

    @ParameterizedTest
    @CsvSource(
        "9007199254740992",
        "9007199254740991",
        "1152921504606846976",
        "-1152921504606846976",
        "0",
        "-0",
        "12345678901234567890.0",
        "12345678901234567890e0",
        "1.5",
        "1E30",
    )
    fun `an exact integer or a number with fraction or exponent is not warned about`(number: String) {
        assertEquals(emptyList(), check("[$number]").where())
    }

    @ParameterizedTest
    @CsvSource("309", "310", "400")
    fun `an integer beyond the double range is read as Infinity`(digits: Int) {
        val number = "2" + "0".repeat(digits - 1)
        val finding = check("[$number]").single()
        assertEquals("2" + "0".repeat(59) + "… is beyond 2^53: JavaScript reads it as Infinity.", finding.message)
    }

    @Test
    fun `a comment is flagged in the strict dialect with its range`() {
        val text = "[1] // c\n/* d */"
        val findings = check(text)
        assertEquals(listOf("comment@4-8", "comment@9-16"), findings.where())
        assertEquals(FindingSeverity.WARNING, findings[0].severity)
        assertEquals(
            "Comments are not allowed in JSON. Rename the file to .jsonc if the tool that reads it accepts them.",
            findings[0].message,
        )
    }

    @Test
    fun `a line comment ends at a line break of either kind`() {
        assertEquals(listOf("comment@4-8"), check("[1] // c\r\n").where())
        assertEquals(listOf("comment@4-8"), check("[1] // c\r").where())
        assertEquals(listOf("comment@4-8"), check("[1] // c\n").where())
    }

    @Test
    fun `a block comment ends at its first closing and may hold stars and slashes`() {
        assertEquals(listOf("comment@4-19"), check("[1] /* a * b / c */").where())
        assertEquals(listOf("comment@4-8"), check("[1] /**/").where())
        assertEquals(listOf("comment@4-9"), check("[1] /***/").where())
    }

    @Test
    fun `a comment is no finding in jsonc`() {
        assertEquals(emptyList(), check("[1] // c\n/* d */", JsonDialect.JSONC).where())
    }

    @Test
    fun `a trailing comma is flagged in the strict dialect with a fix that removes it`() {
        val text = "{\"a\":[1, 2,],}"
        val findings = check(text)
        assertEquals(listOf("trailing-comma@10-11", "trailing-comma@12-13"), findings.where())
        val finding = findings[0]
        assertEquals(FindingSeverity.WARNING, finding.severity)
        assertEquals("Trailing commas are not allowed in JSON.", finding.message)
        val fix = finding.fixes.single()
        assertEquals("Remove trailing comma", fix.title)
        assertEquals(listOf(TextEdit(10, 11, "")), fix.edits)
    }

    @Test
    fun `a trailing comma before an array end and the fix result`() {
        val text = "[1,\n 2 ,\n]"
        val finding = check(text).single()
        assertEquals(7, finding.start)
        assertEquals(8, finding.end)
        val edit =
            finding.fixes
                .single()
                .edits
                .single()
        assertEquals("[1,\n 2 \n]", text.replaceRange(edit.start, edit.end, edit.text))
    }

    @Test
    fun `a trailing comma is no finding in jsonc and a comma between values is none anywhere`() {
        assertEquals(emptyList(), check("{\"a\":[1,2,],}", JsonDialect.JSONC).where())
        assertEquals(emptyList(), check("{\"a\":[1,2],\"b\":3}").where())
    }

    @Test
    fun `a comma before the closing bracket is found with a comment in between`() {
        assertEquals(listOf("trailing-comma@2-3", "comment@4-9"), check("[1, /*c*/ ]").where())
    }

    @Test
    fun `a comma that opens nothing is a syntax error not a trailing comma`() {
        assertEquals(listOf("syntax@1-2"), check("[,]").where())
        assertEquals(listOf("syntax@1-2"), check("{,}").where())
    }

    @Test
    fun `findings are sorted by start`() {
        val mixed = check("{\"a\":[1,/*x*/],\"a\":12345678901234567890,}")
        assertEquals(listOf(7, 8, 15, 19, 39), mixed.map { it.start })
        assertEquals(
            listOf("trailing-comma", "comment", "duplicate-key", "big-integer", "trailing-comma"),
            mixed.map { it.code },
        )
    }

    @Test
    fun `at most 1000 findings are kept, the first by position`() {
        fun duplicates(n: Int) = "{" + (0 until n).joinToString(",") { "\"a\":1" } + "}"
        val capped = check(duplicates(1500))
        assertEquals(1000, capped.size)
        assertEquals(1 + 6 * 1000, capped.last().start)
        assertEquals(1000, check(duplicates(1001)).size)
        assertEquals(999, check(duplicates(1000)).size)
    }

    @Test
    fun `a syntax error beyond the cap is dropped`() {
        val text = "{" + "\"a\":1,".repeat(1500) + "x"
        val findings = check(text)
        assertEquals(1000, findings.size)
        assertTrue(findings.all { it.code == "duplicate-key" })
    }

    @Test
    fun `cancelled is asked every 1024 tokens`() {
        val text = "[" + (1..2046).joinToString(",") + "]"
        var calls = 0
        JsonChecks.check(text, JsonDialect.JSONC) {
            calls++
            false
        }
        assertEquals(3, calls)
    }

    @Test
    fun `a cancelled run stops at the first ask`() {
        val text = "[" + (1..5000).joinToString(",") { "99999999999999999999" } + "]"
        var calls = 0
        val findings =
            JsonChecks.check(text, JsonDialect.JSONC) {
                calls++
                true
            }
        assertEquals(1, calls)
        assertTrue(findings.size < 1100)
    }

    @Test
    fun `a text with fewer than 1024 tokens never asks`() {
        var calls = 0
        JsonChecks.check("[1,2,3]", JsonDialect.JSONC) {
            calls++
            true
        }
        assertEquals(0, calls)
    }
}
