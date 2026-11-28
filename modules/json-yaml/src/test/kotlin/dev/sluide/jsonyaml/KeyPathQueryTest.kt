package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

/** What the query reader makes of a typed path: each step as `label→'name'` or `label→#index`, `p` for a Pointer token. */
class KeyPathQueryTest {
    private fun read(query: String): String =
        when (val parsed = KeyPathQuery.parse(query)) {
            is ParsedQuery.Failure -> {
                "ERR ${parsed.message}"
            }

            is ParsedQuery.Path -> {
                parsed.segments.joinToString(" ") {
                    "${it.label}→" + (it.name?.let { name -> "'$name'" } ?: "#${it.index}") +
                        if (it.pointerToken) "p" else ""
                }
            }
        }

    @ParameterizedTest(name = "{0} reads {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "''|''",
            ".|''",
            ". |''",
            ".a  |.a→'a'",
            ".\"a \" |.\"a \"→'a '",
            "$|''",
            "/a/b|/a→'a'p /b→'b'p",
            "/a~1b/~0|/a~1b→'a/b'p /~0→'~'p",
            "/~01|/~01→'~1'p",
            "/|/→''p",
            "//|/→''p /→''p",
            "/0/1|/0→'0'p /1→'1'p",
            "$.a.b|.a→'a' .b→'b'",
            "$.é_1|.é_1→'é_1'",
            "$.a[0].b|.a→'a' [0]→#0 .b→'b'",
            "$['a b'][\"c\"][12]|['a b']→'a b' [\"c\"]→'c' [12]→#12",
            "$[ 'x' ]|[ 'x' ]→'x'",
            "$[ 7 ]|[ 7 ]→#7",
            ".a.b_c1|.a→'a' .b_c1→'b_c1'",
            ".[0]|[0]→#0",
            ".a[0][\"x\"]|.a→'a' [0]→#0 [\"x\"]→'x'",
            ".\"a b\".c|.\"a b\"→'a b' .c→'c'",
            ".a.[0]|.a→'a' [0]→#0",
            ".A.Z.a.z._.a0.a9.aA.aZ.aa.az.a_|.A→'A' .Z→'Z' .a→'a' .z→'z' ._→'_' .a0→'a0' .a9→'a9' .aA→'aA' .aZ→'aZ' .aa→'aa' .az→'az' .a_→'a_'",
            "a|a→'a'",
            "a.b[1].c|a→'a' .b→'b' [1]→#1 .c→'c'",
            "[a.b]|[a.b]→'a.b'",
            "[0].a|[0]→#0 .a→'a'",
            "a[]|a→'a' []→''",
            "[a]b]|[a]b]→'a]b'",
            "[a[0]]|[a[0]]→'a[0]'",
            "a[1][2]|a→'a' [1]→#1 [2]→#2",
            "a[9]|a→'a' [9]→#9",
            "${'$'}[9]|[9]→#9",
            "a[01]|a→'a' [01]→#1",
            "a b|a b→'a b'",
            "x[a].y|x→'x' [a]→'a' .y→'y'",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `reads the steps of a path`(
        query: String,
        expected: String,
    ) {
        assertEquals(expected, read(query))
    }

    private fun nameOf(query: String) = (KeyPathQuery.parse(query) as ParsedQuery.Path).segments.single().name

    @Test
    fun `resolves every escape of a quoted name`() {
        assertEquals(
            "'\\/\"\b\u000c\n\r\tA",
            nameOf("""${'$'}['\'\\\/\"\b\f\n\r\t${bs}u0041']"""),
        )
    }

    @Test
    fun `reads the four hex digits of a unicode escape in either case`() {
        assertEquals("${hex(0x0af9)}${hex(0x0af9)}", nameOf("${'$'}['${bs}u0aF9${bs}u0AF9']"))
        assertEquals(hex(0x09af), nameOf(".\"${bs}u09af\""))
    }

    private val bs = "\\"

    private fun hex(code: Int) = code.toChar().toString()

    @ParameterizedTest(name = "{0} is not four hex digits")
    @ValueSource(strings = ["/000", ":000", "`000", "g000", "@000", "G000", "00", ""])
    fun `refuses a unicode escape with a character that is not a hex digit`(code: String) {
        assertEquals("ERR Not a path: \\u needs four hex digits", read("${'$'}['\\u$code']"))
    }

    @ParameterizedTest(name = "{0} says {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "/a~2|Not a path: '~' must be followed by 0 or 1",
            "/a~|Not a path: '~' must be followed by 0 or 1",
            "${'$'}x|Not a path: expected '.' or '[' at 'x'",
            "${'$'}.|Not a path: a name must follow '.'",
            "${'$'}.a-b|Not a path: unexpected '-'",
            "${'$'}.a\"|Not a path: unexpected '\"'",
            "${'$'}.\u007f|Not a path: a name must follow '.'",
            "${'$'}[|Not a path: '[' is not closed",
            "${'$'}[1|Not a path: '[' is not closed",
            "${'$'}[a]|Not a path: expected an index or a quoted name after '['",
            "${'$'}['a'x]|Not a path: expected ']' at 'x'",
            "${'$'}[99999999999]|Not a path: the index 99999999999 is too large",
            "${'$'}['a|Not a path: the string is not closed",
            "${'$'}['\\q']|Not a path: unknown escape \\q",
            "${'$'}['\\|Not a path: the string ends after a backslash",
            ".@|Not a path: a name must follow '.'",
            ".`|Not a path: a name must follow '.'",
            ".0|Not a path: a name must follow '.'",
            ".'a'|Not a path: a name must follow '.'",
            ".a.|Not a path: a name must follow '.'",
            ".a@|Not a path: unexpected '@'",
            ".a`|Not a path: unexpected '`'",
            ".a:|Not a path: unexpected ':'",
            ".a\"x\"|Not a path: unexpected '\"'",
            ".\"a\"b|Not a path: expected '.' or '[' at 'b'",
            ".\"a|Not a path: the string is not closed",
            ".a[x]|Not a path: expected an index or a quoted name after '['",
            ".a['b']|Not a path: expected an index or a quoted name after '['",
            ".a[|Not a path: '[' is not closed",
            "a..b|Not a path: a name must follow '.'",
            "a.|Not a path: a name must follow '.'",
            "a]|Not a path: unexpected ']'",
            "a[|Not a path: '[' is not closed",
            "a[1]x|Not a path: '[' is not closed",
            "a[99999999999]|Not a path: the index 99999999999 is too large",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `says why a path is malformed`(
        query: String,
        expected: String,
    ) {
        assertEquals("ERR $expected", read(query))
    }

    @Test
    fun `a JSONPath name takes every non-ASCII character but no control character`() {
        assertEquals(".${0x80.toChar()}→'${0x80.toChar()}'", read("${'$'}.${0x80.toChar()}"))
        assertEquals("ERR Not a path: a name must follow '.'", read("${'$'}.${0x7f.toChar()}"))
    }

    @Test
    fun `removes only line breaks at the ends of a query`() {
        assertEquals(".a→'a'", read("\r\n.a\r\n"))
        assertEquals("  →'  '", read("  "))
        assertEquals(" a →' a '", read(" a "))
    }

    @ParameterizedTest(name = "{0} is unsupported")
    @ValueSource(
        strings = [
            "${'$'}..a", "${'$'}.*", "${'$'}[*]", "${'$'}[?(@.a)]", "${'$'}[0:2]", "${'$'}[:2]",
            "${'$'}[-1]", "${'$'}[0,1]", "${'$'}['a','b']", "${'$'}[]", ".[]", "..", ".*", ".a[]", ".a..b",
            ".a|.b", ".a | .b", ". | .a", ".|.a", ".a, .b", ".a?", ".a b", ".a{", ".a/", ".a-b", ".a+1", ".a==1",
            ".a(", ".a!", ".a&", ".\"a\"|.b", ".[0] | .a", ".a<1",
        ],
    )
    fun `refuses what is not a name or an index`(query: String) {
        assertEquals("ERR Only names and indexes are supported.", read(query))
    }
}
