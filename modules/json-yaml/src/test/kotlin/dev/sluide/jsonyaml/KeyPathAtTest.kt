package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

/** The node at an offset; `‸` in the text marks the offset and is removed before indexing. */
class KeyPathAtTest {
    private fun index(
        text: String,
        dialect: JsonDialect,
    ) = checkNotNull(KeyPaths.json(text, dialect))

    /** `document:jq path` (`root` for the root), or `null`. */
    private fun at(
        marked: String,
        dialect: JsonDialect = JsonDialect.STRICT,
    ): String {
        val offset = marked.indexOf('‸')
        val text = marked.removeRange(offset, offset + 1)
        val found = index(text, dialect).at(offset) ?: return "null"
        return "${found.document}:${KeyPathNotation.jq(found.segments) ?: "root"}"
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{"a":‸1}|0:.a""",
            """{‸"a":1}|0:.a""",
            """{"a‸":1}|0:.a""",
            """{"a":1‸}|0:.a""",
            """{"a": ‸1}|0:.a""",
            """{"a":1‸,"b":2}|0:.a""",
            """{"a":1,‸"b":2}|0:.b""",
            """{"a":1,‸ "b":2}|0:root""",
            """{"a":1, ‸"b":2}|0:.b""",
            """{"a":1 ‸}|0:root""",
            """‸{"a":1}|0:root""",
            """{"a":1}‸|0:root""",
            """{"a":1} ‸|null""",
            """‸ {"a":1}|null""",
            """ ‸{"a":1}|0:root""",
            """[‸1,2]|0:.[0]""",
            """[1‸,2]|0:.[0]""",
            """[1,‸2]|0:.[1]""",
            """[1,2‸]|0:.[1]""",
            """[ ‸ ]|0:root""",
            """[‸]|0:root""",
            """{‸}|0:root""",
            """{"a":{‸}}|0:.a""",
            """{"a":[‸]}|0:.a""",
            """{"a":[{"b":[0,‸1]}]}|0:.a[0].b[1]""",
            """{"a":[{"b":[0,1]‸}]}|0:.a[0].b""",
            """{"a":[{"b":[0,1]}‸]}|0:.a[0]""",
            """[[1,2],[‸3]]|0:.[1][0]""",
            """‸1|0:root""",
            """12‸|0:root""",
            """"x‸y"|0:root""",
            """tr‸ue|0:root""",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `finds the innermost node with the ends included`(
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, at(marked))
    }

    @Test
    fun `names a member by its decoded key`() {
        assertEquals("0:.\"a b\".\"c.d\"[1]", at("""{"a b":{"c.d":[true,‸null]}}"""))
        assertEquals("0:.\"a\\\"b\"", at("""{"a\"b":‸1}"""))
        assertEquals("0:.\"a\u00e9\"", at("""{"a\u00e9":‸1}"""))
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{"a": /* c */ ‸1}|0:.a""",
            """{"a":1 /*c*/ ‸}|0:root""",
            """{"a":1 /*‸c*/ }|0:root""",
            """{"a":1, // c\n‸"b":2}|0:.b""",
            """{"a":1, // ‸c\n"b":2}|0:root""",
            """[1, /* x */ ‸2]|0:.[1]""",
            """[1,]‸|0:root""",
            """{"a":1,‸}|0:root""",
            """{"a":[1,],"b":‸2}|0:.b""",
            """[[1,],‸2]|0:.[1]""",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `accepts comments and trailing commas in JSONC`(
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, at(marked.replace("\\n", "\n"), JsonDialect.JSONC))
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{"a":1,"b":[1,2,‸|0:.b""",
            """{"a":1,"b":[1,2‸,|0:.b[1]""",
            """{"a":1,"b":[1,‸x]}|0:.b""",
            """{"a":1,"b":[1,x‸]}|null""",
            """{"a":1,"b":‸tru}|0:root""",
            """{"a":1,"b":nope‸}|null""",
            """[1,2‸ 3]|0:.[1]""",
            """[1,2 3‸]|null""",
            """x‸|null""",
            """{"a":1}‸ x|0:root""",
            """{"a":1} x‸|null""",
            """{"a":"unterminated‸|null""",
            """{"a":{"b":1‸|0:.a.b""",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `indexes the text before the first syntax error`(
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, at(marked))
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            """{"a":1}\n\n[‸5]\r\n{"b":2}|2:.[0]""",
            """{"a":1}\n\n[5]\r\n{"b‸":2}|3:.b""",
            """{"a":1}\n\n[5]\r\n{"b":2}‸|3:root""",
            """{"a":1}\n‸\n[5]|null""",
            """{"a":1}\n\n[5]‸\r\n{"b":2}|2:root""",
            """{"a":1}\n\n[5]\r‸\n{"b":2}|null""",
            """{"a":1}‸\n{"c":3}|0:root""",
            """{"a":1}\n‸{"c":3}|1:root""",
            """{"a":1}\n{"b":[1,‸x]}\n{"c":3}|1:.b""",
            """{"a":1}\n{"b":[1,x‸]}\n{"c":3}|null""",
            """{"a":1}\n{"b":[1,x]}\n{"c":‸3}|2:.c""",
            """{"a":1}\n  \n{"c":‸3}|2:.c""",
            """{"a":1,"b":[1\r‸\n{"c":3}|null""",
            """{"a":1,"b":[1‸\r\n{"c":3}|0:.b[0]""",
            """\n{"a":‸1}|1:.a""",
            """﻿{"a":‸1}\n{"b":2}|0:.a""",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `indexes each line of JSON Lines as a document`(
        marked: String,
        expected: String,
    ) {
        val text = marked.replace("\\n", "\n").replace("\\r", "\r").replace("\\uFEFF", "﻿")
        assertEquals(expected, at(text, JsonDialect.LINES))
    }

    @Test
    fun `reports the jump offset of every ancestor and the root offset`() {
        val text = " {\"a\":[10,{\"b\":1}]}"
        val found = index(text, JsonDialect.STRICT).at(text.indexOf('1', text.indexOf("\"b\"")))
        assertEquals(
            KeyPathAt(
                listOf(PathSegment.Key("a"), PathSegment.Index(1), PathSegment.Key("b")),
                listOf(text.indexOf("\"a\""), text.indexOf("{\"b\""), text.indexOf("\"b\"")),
                1,
                0,
            ),
            found,
        )
    }

    @Test
    fun `puts the BOM before the root outside every value`() {
        assertEquals(null, index("﻿{}", JsonDialect.STRICT).at(0))
        assertEquals(1, index("﻿{}", JsonDialect.STRICT).at(1)?.rootOffset)
    }

    @ParameterizedTest(name = "[{0}] in {1} has {2} documents")
    @CsvSource(
        delimiter = '|',
        value = [
            "''|STRICT|0",
            "  \\n |STRICT|0",
            "{}|STRICT|1",
            "x|STRICT|1",
            "{}|JSONC|1",
            "''|LINES|0",
            "{}\\n\\n{}\\n|LINES|2",
            "{}\\r\\nx\\r\\n   \\r\\n[]|LINES|3",
            "\\n{}|LINES|1",
        ],
        ignoreLeadingAndTrailingWhitespace = false,
    )
    fun `counts the documents`(
        text: String,
        dialect: JsonDialect,
        expected: Int,
    ) {
        val real = text.replace("\\n", "\n").replace("\\r", "\r")
        assertEquals(expected, index(real, dialect).documents)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   ", "\n"])
    fun `a blank text has no node anywhere`(text: String) {
        val index = index(text, JsonDialect.STRICT)
        assertEquals(null, index.at(0))
        assertEquals(null, index.at(text.length))
    }
}
