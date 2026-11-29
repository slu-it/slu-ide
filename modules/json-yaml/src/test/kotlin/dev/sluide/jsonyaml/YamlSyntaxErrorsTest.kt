package dev.sluide.jsonyaml

import org.junit.jupiter.api.assertTimeoutPreemptively
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The syntax error of a YAML text: where it sits, what it says, what stays before it. */
class YamlSyntaxErrorsTest {
    private fun check(text: String) = YamlChecks.check(text)

    private fun List<Finding>.where() = map { "${it.code}@${it.start}-${it.end}" }

    @Test
    fun `empty, blank and comment-only texts have no findings`() {
        for (text in listOf("", "   \n\n", "# only a comment\n", "  # a\n# b")) {
            assertEquals(emptyList(), check(text), text)
        }
    }

    @Test
    fun `tab indentation is marked at the tab with the problem and no line prefix`() {
        val findings = check("a:\n\tb: 1\n")
        assertEquals(listOf("syntax@3-4"), findings.where())
        assertEquals(FindingSeverity.ERROR, findings.single().severity)
        assertEquals(
            "found character '\\t(TAB)' that cannot start any token. (Do not use \\t(TAB) for indentation)",
            findings.single().message,
        )
    }

    @Test
    fun `an unclosed quote is empty at the end of the text and names the line it started on`() {
        val findings = check("a: \"x\n")
        assertEquals(listOf("syntax@6-6"), findings.where())
        assertEquals(
            "found unexpected end of stream; the quoted scalar started on line 1",
            findings.single().message,
        )
    }

    @Test
    fun `an escape cut off at the end of the text is a syntax error there`() {
        for (text in listOf("\"\\x", "a: 1\nb: \"\\u", "{\"!bb& :a\\x")) {
            val findings = check(text)
            assertEquals(listOf("syntax@${text.length}-${text.length}"), findings.where(), text)
            assertEquals(FindingSeverity.ERROR, findings.single().severity)
            assertEquals("unfinished escape sequence at the end of the text", findings.single().message)
        }
    }

    @Test
    fun `a U escape above 7FFFFFFF is reported at the escape, wherever it stands`() {
        for (hex in listOf("FFFFFFFF", "80000000", "ffffffff")) {
            for (text in listOf("a: \"\\U$hex\"\nb: 1\n", "a: \"\\U$hex\"\n", "- 1\n- \"x\\U$hex")) {
                val at = text.indexOf("\\U")
                val findings = check(text)
                assertEquals(listOf("syntax@$at-${at + 10}"), findings.where(), text)
                assertEquals("the escape \\U$hex is beyond Unicode", findings.single().message, text)
                assertEquals(FindingSeverity.ERROR, findings.single().severity)
            }
        }
    }

    @Test
    fun `a U escape up to 7FFFFFFF and an escaped backslash before U are no error`() {
        assertEquals(emptyList(), check("a: \"\\U0001F600 \\\\UFFFFFFFF\"\n"))
        assertEquals(emptyList(), check("a: '\\U00000041'\n"))
    }

    @Test
    fun `an escape letter after an odd run of backslashes is cut off, after an even run it is an unclosed quote`() {
        val odd = check("a: \"\\\\\\x")
        assertEquals(listOf("syntax@8-8"), odd.where())
        assertEquals("unfinished escape sequence at the end of the text", odd.single().message)
        val even = check("a: \"\\\\x")
        assertEquals(listOf("syntax@7-7"), even.where())
        assertTrue(even.single().message.startsWith("found unexpected end of stream"), even.single().message)
    }

    @Test
    fun `a bad indentation is marked at its character`() {
        val findings = check("a:\n  b: 1\n c: 2\n")
        assertEquals(1, findings.size)
        assertEquals("syntax", findings.single().code)
        assertEquals(11, findings.single().start)
        assertEquals(12, findings.single().end)
    }

    @Test
    fun `a problem in a later line names the context line`() {
        val findings = check("a: [1,\n  2\nb: 3\n")
        assertEquals("syntax", findings.single().code)
        assertTrue(findings.single().message.contains("started on line 1"), findings.single().message)
    }

    @Test
    fun `characters outside the BMP before the error count as two offsets`() {
        // "a: 😀\nb: [\n": the code point index of the end is 10, the UTF-16 offset 11
        val text = "a: \uD83D\uDE00\nb: [\n"
        val findings = check(text)
        assertEquals(listOf("syntax@${text.length}-${text.length}"), findings.where())
    }

    @Test
    fun `an error mark on a supplementary character is two chars wide`() {
        val text = "a: \"x\"\uD83D\uDE00\n"
        val findings = check(text)
        assertEquals(1, findings.size)
        assertEquals(findings.single().start + 2, findings.single().end)
    }

    @Test
    fun `a control character is a syntax error at its offset`() {
        val findings = check("a: \u0001\n")
        assertEquals(listOf("syntax@3-4"), findings.where())
        assertEquals("the character U+0001 is not allowed in YAML", findings.single().message)
    }

    @Test
    fun `a control character after a supplementary character is placed in UTF-16 offsets`() {
        val findings = check("a: \uD83D\uDE00\u0001\n")
        assertEquals(listOf("syntax@5-6"), findings.where())
    }

    @Test
    fun `a leading BOM gives no finding and does not shift offsets`() {
        assertEquals(emptyList(), check("\uFEFFa: 1\n"))
        assertEquals(emptyList(), check("\uFEFF"))
        assertEquals(listOf("syntax@4-5"), check("\uFEFFa:\n\tb\n").where())
    }

    @Test
    fun `an unsupported major version is a syntax error at the directive`() {
        val findings = check("%YAML 2.0\n---\na\n")
        assertEquals(listOf("syntax@0-1"), findings.where())
        assertEquals("found incompatible YAML document (version 1.* is required)", findings.single().message)
    }

    @Test
    fun `nesting deeper than 200 levels stops with an error at the opening bracket`() {
        val text = "[".repeat(201)
        val findings = check(text)
        assertEquals(listOf("syntax@200-201"), findings.where())
        assertEquals("nested deeper than 200 levels", findings.single().message)
        assertEquals(emptyList(), check("[".repeat(200) + "]".repeat(200)))
    }

    @Test
    fun `a hundred thousand open brackets end with the depth finding and no stack overflow`() {
        val findings = assertTimeoutPreemptively(Duration.ofSeconds(10)) { check("[".repeat(100_000)) }
        assertEquals(listOf("syntax@200-201"), findings.where())
    }

    @Test
    fun `block nesting deeper than 200 levels is the same finding`() {
        val text = (0..200).joinToString("\n") { " ".repeat(it) + "k$it:" }
        val findings = check(text)
        assertEquals("nested deeper than 200 levels", findings.single().message)
    }

    @Test
    fun `a cancelled check stops at the first ask`() {
        val text = "- 1\n".repeat(200_000)
        var calls = 0
        val findings =
            assertTimeoutPreemptively(Duration.ofSeconds(5)) {
                YamlChecks.check(text) {
                    calls++
                    true
                }
            }
        assertEquals(1, calls)
        assertEquals(emptyList(), findings)
    }

    @Test
    fun `a check that is not cancelled is asked every 1024 events`() {
        var calls = 0
        YamlChecks.check("- 1\n".repeat(5_000)) {
            calls++
            false
        }
        // 5000 items: 1 sequence start, 5000 scalars, ends and document events: about 5000 events
        assertTrue(calls in 4..5, "asked $calls times")
    }

    @Test
    fun `without a cancel callback a long text is checked to its end`() {
        val findings = check("- 1\n".repeat(3_000) + "- a: 1\n  a: 2\n")
        assertEquals(listOf("duplicate-key"), findings.map { it.code })
    }

    @Test
    fun `a context on the line of the problem is not named`() {
        assertEquals("expected ',' or ']', but got }", check("a: [1, 2}\n").single().message)
    }

    @Test
    fun `the line a context started on counts CRLF and a lone CR as one break`() {
        val message = "started on line 2"
        assertTrue(check("a: 1\r\nb: \"x\r\ny").single().message.endsWith(message))
        assertTrue(check("a: 1\rb: \"x\ry").single().message.endsWith(message))
    }

    @Test
    fun `a 2 MB scalar is checked in linear time`() {
        // 2 MB checks in 0.25 s here, far inside the 30 s limit even on slow runners and in parallel builds; a scan
        // quadratic in the scalar would take hours (20 MB took 18 s and failed under the full build's load)
        val text = "a: " + "x".repeat(2_000_000) + "\n"
        val findings = assertTimeoutPreemptively(Duration.ofSeconds(30)) { check(text) }
        assertEquals(emptyList(), findings)
    }
}
