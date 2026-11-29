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
    /** The text with `«»` around the replaced token, then `doc ROLE path keys quoted indent`; `null` for no place. */
    private fun place(
        marked: String,
        dialect: JsonDialect? = JsonDialect.JSONC,
    ): String {
        val raw = marked.replace("\\n", "\n")
        val caret = raw.indexOf('‸')
        val text = raw.removeRange(caret, caret + 1)
        val found = CompletionPlaces.at(text, caret, false, dialect) ?: return "null"
        val shown =
            StringBuilder(text)
                .insert(found.replaceEnd, '»')
                .insert(found.replaceStart, '«')
        val path =
            found.path.joinToString("/") {
                when (it) {
                    is PathSegment.Key -> it.name
                    is PathSegment.Index -> "#${it.index}"
                }
            }
        val keys = found.presentKeys.sorted().joinToString(",")
        return "$shown;${found.document} ${found.role} ${path.ifEmpty { "-" }} keys=$keys q=${found.quoted} " +
            "i=[${found.indent}]"
    }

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
            """{"a": "x‸y, "b": 1}|{"a": «"xy», "b": 1};0 VALUE a keys= q=true i=[]""",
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
        assertEquals(expected.replace("\\n", "\n"), place(marked))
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
        assertEquals(expected.replace("\\n", "\n"), place(marked))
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
        assertEquals(expected.replace("\\n", "\n"), place(marked))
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
        assertEquals(expected.replace("\\t", "\t").replace("\\n", "\n"), place(marked.replace("\\t", "\t")))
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
