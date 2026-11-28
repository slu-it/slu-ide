package dev.sluide.jsonyaml

import org.junit.jupiter.api.assertTimeoutPreemptively
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** JSON Lines (each line a strict value of its own) and input made to hurt. */
class JsonLinesAndHostileTest {
    private fun lines(text: String) = JsonChecks.check(text, JsonDialect.LINES)

    private fun strict(text: String) = JsonChecks.check(text, JsonDialect.STRICT)

    private fun List<Finding>.where() = map { "${it.code}@${it.start}-${it.end}" }

    @Test
    fun `errors on two lines are both reported with whole-text offsets`() {
        val findings = lines("{\"a\":1\n[1 2]\n")
        assertEquals(listOf("syntax@6-6", "syntax@10-11"), findings.where())
        assertEquals("The object opened on line 1 is not closed.", findings[0].message)
        assertEquals("Expected ',' or ']' after the value.", findings[1].message)
    }

    @Test
    fun `an open container names its line in the whole text`() {
        assertEquals("The array opened on line 2 is not closed.", lines("1\n[").single().message)
        assertEquals(listOf("syntax@3-3"), lines("1\n[").where())
    }

    @Test
    fun `blank lines are skipped and CRLF line ends work`() {
        val findings = lines("{\"a\":1,\"a\":2}\r\n\r\n   \r\n[1,]\r\n")
        assertEquals(listOf("duplicate-key@7-10", "trailing-comma@24-25"), findings.where())
        assertEquals(emptyList(), lines("\n\n  \n"))
    }

    @Test
    fun `a line is strict about comments and trailing commas`() {
        assertEquals(listOf("comment@2-6"), lines("1 // c").where())
        assertEquals(listOf("trailing-comma@2-3"), lines("[1,]").where())
    }

    @Test
    fun `duplicate keys are per object within a line`() {
        assertEquals(emptyList(), lines("{\"a\":1}\n{\"a\":2}\n").where())
        assertEquals(listOf("duplicate-key@15-18"), lines("{\"a\":1}\n{\"a\":1,\"a\":2}").where())
    }

    @Test
    fun `an error leaves no keys behind for the next line`() {
        assertEquals(listOf("syntax@10-10"), lines("{\"a\":1,\"b\"\n{\"a\":2,\"b\":3}").where())
    }

    @Test
    fun `a block comment does not continue on the next line`() {
        assertEquals(listOf("syntax@0-2", "syntax@3-4"), lines("/*\n*/1").where())
    }

    @Test
    fun `two values on one line are an error`() {
        assertEquals(listOf("syntax@2-3"), lines("1 2").where())
    }

    @Test
    fun `a leading blank line does not merge the lines`() {
        assertEquals(emptyList(), lines("\n1\n2"))
    }

    @Test
    fun `the line index is built once for many open containers`() {
        val text = "[\n".repeat(1000) + "1\n".repeat(5_000_000)
        val findings = assertTimeoutPreemptively(Duration.ofSeconds(5)) { lines(text) }
        assertEquals(1000, findings.size)
    }

    @Test
    fun `lines errors are capped at 1000 in order`() {
        val findings = lines("]\n".repeat(1500))
        assertEquals(1000, findings.size)
        assertEquals(2 * 999, findings.last().start)
    }

    @Test
    fun `a cancelled run stops reading lines at the first ask`() {
        val text = "1\n".repeat(200_000)
        var calls = 0
        val findings =
            assertTimeoutPreemptively(Duration.ofSeconds(5)) {
                JsonChecks.check(text, JsonDialect.LINES) {
                    calls++
                    true
                }
            }
        assertEquals(1, calls)
        assertEquals(emptyList(), findings)
    }

    @Test
    fun `a leading byte order mark is skipped only at the start of the text`() {
        val findings = lines("\uFEFF{\"a\":1,\"a\":2}\n[1,]")
        assertEquals(listOf("duplicate-key@8-11", "trailing-comma@17-18"), findings.where())
        assertEquals(listOf("syntax@2-3"), lines("1\n\uFEFF2").where())
        assertEquals("Expected a value, found 'U+FEFF'.", lines("1\n\uFEFF2").single().message)
    }

    @Test
    fun `an error at the end of a CRLF line is placed before the carriage return`() {
        val findings = lines("{\"a\":1\r\n[1 2]\r\n")
        assertEquals(listOf("syntax@6-6", "syntax@11-12"), findings.where())
    }

    @Test
    fun `100000 nested arrays report the unclosed array without overflowing`() {
        val text = "[".repeat(100_000)
        val finding = strict(text).single()
        assertEquals(
            Finding(100_000, 100_000, FindingSeverity.ERROR, "The array opened on line 1 is not closed.", "syntax"),
            finding,
        )
    }

    @Test
    fun `100000 nested objects with keys report the unclosed object`() {
        val finding = strict("{\"a\":".repeat(100_000)).single()
        assertEquals("The object opened on line 1 is not closed.", finding.message)
    }

    @Test
    fun `100000 nested arrays that close are valid`() {
        assertEquals(emptyList(), strict("[".repeat(100_000) + "]".repeat(100_000)))
    }

    @Test
    fun `a 50 MB string value is read in linear time`() {
        val text = "\"" + "a".repeat(50_000_000) + "\""
        val findings = assertTimeoutPreemptively(Duration.ofSeconds(20)) { strict(text) }
        assertEquals(emptyList(), findings)
    }

    @Test
    fun `a 50 MB unclosed string is an error in linear time`() {
        val text = "[\"" + "a".repeat(50_000_000)
        val findings = assertTimeoutPreemptively(Duration.ofSeconds(20)) { strict(text) }
        assertEquals("The string is not closed.", findings.single().message)
    }

    @Test
    fun `lone surrogates and a NUL are handled`() {
        assertEquals(emptyList(), strict("\"\uD800 \uDC00\""))
        assertEquals(emptyList(), strict("{\"\uD800\":1}"))
        assertEquals("Control character U+0000 must be escaped in a string.", strict("\"\u0000\"").single().message)
        assertEquals("Expected a value, found 'U+0000'.", strict("\u0000").single().message)
    }

    @Test
    fun `duplicate lone surrogate keys are compared by value`() {
        assertEquals(listOf("duplicate-key@7-10"), strict("{\"\uD800\":1,\"\uD800\":2}").where())
    }

    @Test
    fun `huge numbers stay cheap`() {
        val text = "[" + "9".repeat(5_000_000) + "]"
        val findings = assertTimeoutPreemptively(Duration.ofSeconds(20)) { strict(text) }
        val message = findings.single().message
        assertTrue(message.endsWith("reads it as Infinity."))
        assertTrue(message.length < 200)
    }
}
