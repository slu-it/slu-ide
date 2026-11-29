package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration

/** The place of completion in JSON; `‸` marks the caret and is removed, `\n` in a table row is a line break. */
class CompletionPlacesJsonTest {
    private fun place(
        marked: String,
        dialect: JsonDialect? = JsonDialect.JSONC,
    ) = renderPlace(marked, false, dialect)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{‸|{«»;0 KEY - keys= q=false i=[]""",
            """{"na‸"}|{«"na"»};0 KEY - keys= q=true i=[]""",
            """{"na‸|{«"na»;0 KEY - keys= q=true i=[]""",
            """{"na‸me": 1}|{«"name"»: 1};0 KEY - keys= q=true i=[]""",
            """{na‸|{«na»;0 KEY - keys= q=false i=[]""",
            """{"a": 1, ‸|{"a": 1, «»;0 KEY - keys=a q=false i=[]""",
            """{"a": 1,‸}|{"a": 1,«»};0 KEY - keys=a q=false i=[]""",
            """{"a": 1, ‸"b": 2}|{"a": 1, «»"b": 2};0 KEY - keys=a,b q=false i=[]""",
            """{"a": ‸|{"a": «»;0 VALUE a keys= q=false i=[]""",
            """{"a":‸|{"a":«»;0 VALUE a keys= q=false i=[]""",
            """{"a": "x‸|{"a": «"x»;0 VALUE a keys= q=true i=[]""",
            """{"a": "x‸"}|{"a": «"x"»};0 VALUE a keys= q=true i=[]""",
            """{"a": "x‸y, "b": 1}|{"a": «"xy, "»b": 1};0 VALUE a keys= q=true i=[]""",
            """{"a": tr‸|{"a": «tr»;0 VALUE a keys= q=false i=[]""",
            """{"a": 12‸}|{"a": «12»};0 VALUE a keys= q=false i=[]""",
            """{"a": {"b": [ {‸|{"a": {"b": [ {«»;0 KEY a/b/#0 keys= q=false i=[]""",
            """{"a": {"b": [ {"c": 1}, {‸|{"a": {"b": [ {"c": 1}, {«»;0 KEY a/b/#1 keys= q=false i=[]""",
            """{"a": {"b": 1}, "c": ‸|{"a": {"b": 1}, "c": «»;0 VALUE c keys= q=false i=[]""",
            """[1, ‸|[1, «»;0 VALUE #1 keys= q=false i=[]""",
            """[‸]|[«»];0 VALUE #0 keys= q=false i=[]""",
            """["a", "b‸|["a", «"b»;0 VALUE #1 keys= q=true i=[]""",
            """{"a": [1,‸]}|{"a": [1,«»]};0 VALUE a/#1 keys= q=false i=[]""",
            """‸|«»;0 VALUE - keys= q=false i=[]""",
            """  ‸|  «»;0 VALUE - keys= q=false i=[]""",
        ],
    )
    fun `finds the role, the path and the token`(
        marked: String,
        expected: String,
    ) {
        assertEquals(unescape(expected), place(marked))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{ // x\n  ‸|{ // x\n  «»;0 KEY - keys= q=false i=[  ]""",
            """{ /* a */ ‸|{ /* a */ «»;0 KEY - keys= q=false i=[]""",
            """{ /* a\n b */ "x‸|{ /* a\n b */ «"x»;0 KEY - keys= q=true i=[ ]""",
            """{ // "x‸|null""",
            """{ // x‸|null""",
            """{ /* a ‸|null""",
            """{ /* a */‸|{ /* a */«»;0 KEY - keys= q=false i=[]""",
            """{"a": "// not a comment", ‸|{"a": "// not a comment", «»;0 KEY - keys=a q=false i=[]""",
            """{"a/*": 1, ‸|{"a/*": 1, «»;0 KEY - keys=a/* q=false i=[]""",
        ],
    )
    fun `skips comments and finds none inside one`(
        marked: String,
        expected: String,
    ) {
        assertEquals(unescape(expected), place(marked))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{"a": 1}‸|null""",
            """{} ‸|null""",
            """{"a" ‸|null""",
            """{"a"‸|null""",
            """{"a": 1 ‸|null""",
            """{"a": 1 "x‸|null""",
            """{"a": "x" ‸|null""",
            """{"na\n‸|null""",
            """"a"‸|null""",
        ],
    )
    fun `gives no place after a finished token or in a string that is no key or value`(marked: String) {
        assertEquals("null", place(marked))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{‸ "b" 1 ]]|{«» "b" 1 ]];0 KEY - keys= q=false i=[]""",
            """{"a": 1, ‸ garbage }}}|{"a": 1, «» garbage }}};0 KEY - keys=a q=false i=[]""",
            """{"a": 1, ‸ "b": ] "c": 2}|{"a": 1, «» "b": ] "c": 2};0 KEY - keys=a,b q=false i=[]""",
            """{"a": 1, ‸ "b": {"x": 1, "y": [2, {"z": 3}]}, "c": 4}|{"a": 1, «» "b": {"x": 1, "y": [2, {"z": 3}]}, "c": 4};0 KEY - keys=a,b,c q=false i=[]""",
            """{"na‸", "b": 1}|{«"na"», "b": 1};0 KEY - keys=b q=true i=[]""",
            """{"b": 1, "b‸": 2}|{"b": 1, «"b"»: 2};0 KEY - keys=b q=true i=[]""",
            """{"a b": 1, "a\"b": 2, "n‸|{"a b": 1, "a\"b": 2, «"n»;0 KEY - keys=a b,a"b q=true i=[]""",
            """{‸ b: 1, "c": 2}|{«» b: 1, "c": 2};0 KEY - keys=b,c q=false i=[]""",
            """{"a": 1 "b": 2, ‸|{"a": 1 "b": 2, «»;0 KEY - keys=a q=false i=[]""",
            """{"a": "x‸ ]|{"a": «"x» ];0 VALUE a keys= q=true i=[]""",
        ],
    )
    fun `finds the keys already present in the object, also behind the caret and in broken text`(
        marked: String,
        expected: String,
    ) {
        assertEquals(unescape(expected), place(marked))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{\n  "a": 1,\n  ‸|{\n  "a": 1,\n  «»;0 KEY - keys=a q=false i=[  ]""",
            """{\n\t"a": {\n\t\t"b‸|{\n\t"a": {\n\t\t«"b»;0 KEY a keys= q=true i=[\t\t]""",
            """{"a": 1,\n   ‸}|{"a": 1,\n   «»};0 KEY - keys=a q=false i=[   ]""",
        ],
    )
    fun `takes the indentation of the line`(
        marked: String,
        expected: String,
    ) {
        assertEquals(unescape(expected), place(marked))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """[1, 2, ‸|[1, 2, «»;0 VALUE #2 keys= q=false i=[]""",
            """[[], ‸|[[], «»;0 VALUE #1 keys= q=false i=[]""",
            """[1 2, ‸|[1 2, «»;0 VALUE #1 keys= q=false i=[]""",
            """{na: 1, ‸|{na: 1, «»;0 KEY - keys=na q=false i=[]""",
            """{"na\n, ‸|{"na\n, «»;0 KEY - keys=na q=false i=[]""",
            """, ‸|, «»;0 VALUE - keys= q=false i=[]""",
            """: ‸|: «»;0 VALUE - keys= q=false i=[]""",
            """} ‸|} «»;0 VALUE - keys= q=false i=[]""",
            """] ‸|] «»;0 VALUE - keys= q=false i=[]""",
            """[ } ‸|[ } «»;0 VALUE #0 keys= q=false i=[]""",
            """{ ] ‸|{ ] «»;0 KEY - keys= q=false i=[]""",
            """{ : ‸|{ : «»;0 KEY - keys= q=false i=[]""",
            """{"a": 1 : ‸|null""",
            """{"a‸b_c-d.e${'$'}f9": 1}|{«"ab_c-d.e${'$'}f9"»: 1};0 KEY - keys= q=true i=[]""",
            """{"‸", "b": "\u12"}|{«""», "b": "\u12"};0 KEY - keys=b q=true i=[]""",
            """{"\u": 1, "‸|{"\u": 1, «"»;0 KEY - keys=\u q=true i=[]""",
            """{"‸", "\u"|{«""», "\u";0 KEY - keys= q=true i=[]""",
            """{"@ty‸pes/node": 1}|{«"@types/node"»: 1};0 KEY - keys= q=true i=[]""",
            """{"a‸b, "c": 1}|{«"ab, "»c": 1};0 KEY - keys= q=true i=[]""",
            """{"a‸b\"c": 1}|{«"ab\"c"»: 1};0 KEY - keys= q=true i=[]""",
            """{"a‸b:c": 1}|{«"ab:c"»: 1};0 KEY - keys= q=true i=[]""",
            """{"a\‸"b": 1}|{«"a\"b"»: 1};0 KEY - keys= q=true i=[]""",
            """{"a‸b,\n "c": 1}|{«"ab»,\n "c": 1};0 KEY - keys=c q=true i=[]""",
            """{"a\\n, "‸|{"a\\n, «"»;0 KEY - keys=a\ q=true i=[]""",
            """{"‸", "a\\n: 1}|{«""», "a\\n: 1};0 KEY - keys=a\ q=true i=[]""",
            """{"a": tr‸ue}|{"a": «true»};0 VALUE a keys= q=false i=[]""",
            """{na‸me: 1}|{«name»: 1};0 KEY - keys= q=false i=[]""",
            """{"a": tr ue‸}|null""",
            """{"a": 1, // c\n "‸|{"a": 1, // c\n «"»;0 KEY - keys=a q=true i=[ ]""",
            """{"a": 1, // c\r "‸|{"a": 1, // c\r «"»;0 KEY - keys=a q=true i=[ ]""",
            """{"a": tr‸ue, "b": 1}|{"a": «true», "b": 1};0 VALUE a keys= q=false i=[]""",
            """{na‸me\x: 1}|{«name»\x: 1};0 KEY - keys=\x q=false i=[]""",
            """{"a‸b\|{«"ab»\;0 KEY - keys= q=true i=[]""",
            """{"a\‸|{«"a\»;0 KEY - keys= q=true i=[]""",
            """{"a\‸\n"b": 1}|{«"a\»\n"b": 1};0 KEY - keys=b q=true i=[]""",
            """{"a‸b\\n"c": 1}|{«"ab»\\n"c": 1};0 KEY - keys=c q=true i=[]""",
            """{"a‸b\r"c": 1}|{«"ab»\r"c": 1};0 KEY - keys=c q=true i=[]""",
            """{"a‸b\c|{«"ab»\c;0 KEY - keys= q=true i=[]""",
            """{"a‸b c": 1}|{«"ab c"»: 1};0 KEY - keys= q=true i=[]""",
        ],
    )
    fun `follows stray tokens, mismatched brackets and the characters of a token`(
        marked: String,
        expected: String,
    ) {
        assertEquals(unescape(expected), place(marked))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{ /*/ ‸|null""",
            """{ /* a ‸ */ }|null""",
            """{ // x\r\n  ‸|{ // x\r\n  «»;0 KEY - keys= q=false i=[  ]""",
            """{ // x\r  ‸|{ // x\r  «»;0 KEY - keys= q=false i=[  ]""",
            """{\r  ‸|{\r  «»;0 KEY - keys= q=false i=[  ]""",
            """{\n\t ‸|{\n\t «»;0 KEY - keys= q=false i=[\t ]""",
            """{‸ "b": 1} {"x": 1}|{«» "b": 1} {"x": 1};0 KEY - keys=b q=false i=[]""",
            """{‸ "b": 1|{«» "b": 1;0 KEY - keys=b q=false i=[]""",
            """{‸ "b": 1 /* x|{«» "b": 1 /* x;0 KEY - keys=b q=false i=[]""",
            """{‸ // "z": 1\n "b": 1}|{«» // "z": 1\n "b": 1};0 KEY - keys=b q=false i=[]""",
            """{‸ /* "z": 1 */ "b": 1}|{«» /* "z": 1 */ "b": 1};0 KEY - keys=b q=false i=[]""",
            """{‸ /*/ "b": 1 */ "c": 1}|{«» /*/ "b": 1 */ "c": 1};0 KEY - keys=c q=false i=[]""",
            """{‸ /* "z" */ "b": 1}|{«» /* "z" */ "b": 1};0 KEY - keys=b q=false i=[]""",
            """{‸ /* x */"b": 1}|{«» /* x */"b": 1};0 KEY - keys=b q=false i=[]""",
            """{‸ // "z": 1\r "b": 1}|{«» // "z": 1\r "b": 1};0 KEY - keys=b q=false i=[]""",
        ],
    )
    fun `handles comments, line breaks and the end of the text`(
        marked: String,
        expected: String,
    ) {
        assertEquals(unescape(expected), place(marked))
    }

    @Test
    fun `unescapes the keys it reports as far as their escapes are complete`() {
        val cases =
            mapOf(
                "\\u0041b" to "Ab",
                "\\u\u0660\u0660\u0664\u0661" to "\\u\u0660\u0660\u0664\u0661",
                "\\u00e9" to "\u00e9",
                "\\u00E9" to "\u00e9",
                "\\u0041" to "A",
                "\\u0000" to "\u0000",
                "\\uffff" to "\uffff",
                "\\uFFFF" to "\uffff",
                "\\uaaaa" to "\uaaaa",
                "\\uAAAA" to "\uaaaa",
                "\\u9999" to "\u9999",
                "\\u000g" to "\\u000g",
                "\\u000G" to "\\u000G",
                "\\u000:" to "\\u000:",
                "\\u000/" to "\\u000/",
                "\\u000@" to "\\u000@",
                "\\u000`" to "\\u000`",
                "\\u0041\\u0042" to "AB",
                "a\\\"b" to "a\"b",
                "a\\\\b" to "a\\b",
                "a\\/b" to "a/b",
                "\\b\\f\\n\\r\\t" to "\b\u000c\n\r\t",
                "\\u12" to "\\u12",
                "\\u123" to "\\u123",
                "\\u12G4" to "\\u12G4",
                "x\\u" to "x\\u",
            )
        for ((raw, key) in cases) {
            val text = "{\"$raw\": 1, \""
            assertEquals(setOf(key), CompletionPlaces.at(text, text.length, false, null)?.presentKeys, raw)
        }
    }

    @Test
    fun `JSON Lines has no place`() {
        assertNull(CompletionPlaces.at("{\"a\": 1}\n{", 10, false, JsonDialect.LINES))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = ["STRICT", "JSONC"])
    fun `treats strict and JSONC alike and accepts no dialect`(dialect: JsonDialect) {
        assertEquals("{«»;0 KEY - keys= q=false i=[]", place("{‸", dialect))
        assertEquals("{«»;0 KEY - keys= q=false i=[]", place("{‸", null))
    }

    @ParameterizedTest(name = "caret {0}")
    @CsvSource(delimiter = '|', value = ["-1", "5"])
    fun `a caret outside the text has no place`(caret: Int) {
        assertNull(CompletionPlaces.at("{\"a\"", caret, false, JsonDialect.STRICT))
    }

    @Test
    fun `skips a byte order mark`() {
        assertEquals("\uFEFF{«»;0 KEY - keys= q=false i=[]", place("\uFEFF{‸"))
        assertEquals("\uFEFF«»;0 VALUE - keys= q=false i=[]", place("\uFEFF‸"))
    }

    @Test
    fun `scans 100000 nested objects and 8 MiB without recursion`() {
        val deep = "{\"a\":".repeat(100_000) + "{"
        val found =
            assertTimeoutPreemptively(
                Duration.ofSeconds(20),
                ThrowingSupplier {
                    CompletionPlaces.at(deep, deep.length, false, null)
                },
            )
        assertEquals(100_000, found?.path?.size)
        assertEquals(CompletionPlace.Role.KEY, found?.role)
        val wide = "{" + "\"key\": \"value\", ".repeat(600_000) + "\"k"
        assertTrue(wide.length > 8 * 1024 * 1024)
        val big =
            assertTimeoutPreemptively(
                Duration.ofSeconds(10),
                ThrowingSupplier {
                    CompletionPlaces.at(wide, wide.length, false, null)
                },
            )
        assertEquals(setOf("key"), big?.presentKeys)
    }
}
