package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.stream.Stream

class KeyPathFindTest {
    private companion object {
        const val DOC =
            """{"spec":{"containers":[{"image":"x"},{"image":"y","a.b":1,"x/y":2,"~":3,"it's":4,"":5,"0":6}],""" +
                """"name":"n"},"list":[[1,2],[3]]}"""

        /** A query and the snippet of [DOC] where it must land. */
        private fun found(
            query: String,
            snippet: String,
        ) = Arguments.of(query, DOC.indexOf(snippet))

        private fun at(
            query: String,
            offset: Int,
        ) = Arguments.of(query, offset)

        private fun root(query: String) = Arguments.of(query, 0)

        @JvmStatic
        fun found(): Stream<Arguments> =
            Stream.of(
                root("."),
                root("$"),
                root(""),
                found(".spec", "\"spec\""),
                found(".spec\r\n", "\"spec\""),
                found("\n.spec", "\"spec\""),
                found(".spec.containers[1].image", "\"image\":\"y\""),
                found(".spec.containers[0]", "{\"image\":\"x\"}"),
                found(".spec.\"containers\"[0].image", "\"image\":\"x\""),
                found(".[\"spec\"].containers.[0]", "{\"image\":\"x\"}"),
                found(".spec.containers[1].\"a.b\"", "\"a.b\""),
                found(".spec.containers[1].\"it's\"", "\"it's\""),
                found(".spec.containers[1].\"\"", "\"\":5"),
                found(".spec.containers[1].\"0\"", "\"0\":6"),
                found(".spec.containers[1].\"\\u0061.b\"", "\"a.b\""),
                at(".list[1][0]", DOC.indexOf("[3]") + 1),
                found("$.spec.name", "\"name\""),
                found("$['spec']['containers'][1]['a.b']", "\"a.b\""),
                found("$[\"spec\"].containers[1][\"it's\"]", "\"it's\""),
                found("$.spec.containers[1]['it\\'s']", "\"it's\""),
                found("$['spec'].containers[1]['x/y']", "\"x/y\""),
                at("$.list[0][1]", DOC.indexOf("[1,2]") + 3),
                found("$.spec.containers[ 1 ].image", "\"image\":\"y\""),
                found("/spec", "\"spec\""),
                found("/spec/containers/1/image", "\"image\":\"y\""),
                found("/spec/containers/1/x~1y", "\"x/y\""),
                found("/spec/containers/1/~0", "\"~\""),
                found("/spec/containers/1/", "\"\":5"),
                found("/spec/containers/1/0", "\"0\":6"),
                found("/spec/containers/0", "{\"image\":\"x\"}"),
                at("/list/1/0", DOC.indexOf("[3]") + 1),
                found("spec.name", "\"name\""),
                found("spec.containers[1].image", "\"image\":\"y\""),
                found("spec.containers[1][a.b]", "\"a.b\""),
                found("spec.containers[1][x/y]", "\"x/y\""),
                found("spec.containers[1][]", "\"\":5"),
                found("spec.containers[1].0", "\"0\":6"),
                at("list[1][0]", DOC.indexOf("[3]") + 1),
                found("spec[containers][0]", "{\"image\":\"x\"}"),
                found("[list][0]", "[1,2]"),
            )

        @JvmStatic
        fun missing(): Stream<Arguments> =
            Stream.of(
                Arguments.of(".nope", "Not found: .nope"),
                Arguments.of(".spec.list", "Not found: .list"),
                Arguments.of(".list.\"0\"", "Not found: .\"0\""),
                Arguments.of("$.list['0']", "Not found: ['0']"),
                Arguments.of("list.0", "Not found: .0"),
                Arguments.of(".spec.containers[3]", "Not found: [3]"),
                Arguments.of(".spec.containers.image", "Not found: .image"),
                Arguments.of(".spec[0]", "Not found: [0]"),
                Arguments.of(".spec.containers[0].image.deeper", "Not found: .deeper"),
                Arguments.of(".spec.\"a b\"", "Not found: .\"a b\""),
                Arguments.of("$.spec.nope", "Not found: .nope"),
                Arguments.of("$.spec['no.pe']", "Not found: ['no.pe']"),
                Arguments.of("$.list[2]", "Not found: [2]"),
                Arguments.of("/spec/zz", "Not found: /zz"),
                Arguments.of("/spec/containers/2", "Not found: /2"),
                Arguments.of("/spec/containers/01", "Not found: /01"),
                Arguments.of("nope.x", "Not found: nope"),
                Arguments.of("spec.nope", "Not found: .nope"),
                Arguments.of("spec[nope]", "Not found: [nope]"),
                Arguments.of("spec.containers[7]", "Not found: [7]"),
            )

        @JvmStatic
        fun unsupported(): Stream<String> =
            Stream.of(
                "$..a",
                "$.*",
                "$[*]",
                "$[?(@.a)]",
                "$.a[?(@.b > 1)]",
                "$[0:2]",
                "$[-1]",
                "$[0,1]",
                "$['a','b']",
                ".[]",
                "..",
                ".spec[]",
                ".*",
            )
    }

    private fun docIndex() = checkNotNull(KeyPaths.json(DOC, JsonDialect.STRICT))

    @ParameterizedTest(name = "{0} lands at {1}")
    @MethodSource("found")
    fun `finds the node of a query in the four notations`(
        query: String,
        offset: Int,
    ) {
        assertEquals(KeyPathFind.Found(offset), docIndex().find(query, 0))
    }

    @ParameterizedTest(name = "{0} says {1}")
    @MethodSource("missing")
    fun `names the first segment without a match`(
        query: String,
        message: String,
    ) {
        assertEquals(KeyPathFind.NotFound(message), docIndex().find(query, 0))
    }

    @ParameterizedTest(name = "{0} is unsupported")
    @MethodSource("unsupported")
    fun `refuses wildcards, filters, slices and negative indexes`(query: String) {
        assertEquals(KeyPathFind.NotFound("Only names and indexes are supported."), docIndex().find(query, 0))
    }

    @ParameterizedTest(name = "{0} is not a path")
    @ValueSource(
        strings = [
            "\$x", "$.", "$[", "$['a", "$['a'x]", "$[a]", "$[1", "$.a.", ".a[", ".a[x]", ".\"a",
            ".a.", "/a~2", "/a~", "a..b", "a[", "[1", "[x", ".a[99999999999]", "a[1]x",
            "$['\\q']", "$['\\u12']", ".\"\\", "a]", "a[b]c",
        ],
    )
    fun `says why a query is malformed`(query: String) {
        val result = docIndex().find(query, 0)
        assertTrue(
            result is KeyPathFind.NotFound && result.message.startsWith("Not a path: ") && result.message.length > 12,
            "$query gave $result",
        )
    }

    @ParameterizedTest(name = "round trip of {0}")
    @MethodSource("dev.sluide.jsonyaml.KeyPathNotationTest#cases")
    fun `finds every written path again in all four notations`(case: KeyPathNotationTest.Case) {
        val text = nest(case.path, 0)
        val index = checkNotNull(KeyPaths.json(text, JsonDialect.STRICT))
        val queries =
            listOf("jq" to case.jq, "jsonPath" to case.jsonPath, "pointer" to case.pointer, "dotted" to case.dotted)
                .mapNotNull { (name, query) -> query?.let { name to it } }
        for ((name, query) in queries) {
            val result = index.find(query, 0)
            assertTrue(result is KeyPathFind.Found, "$name $query in $text gave $result")
            assertEquals(case.path, index.at((result as KeyPathFind.Found).offset)?.segments, "$name $query")
        }
    }

    private fun nest(
        path: List<PathSegment>,
        position: Int,
    ): String =
        when (val segment = path.getOrNull(position)) {
            null -> "0"
            is PathSegment.Index -> "[" + "0,".repeat(segment.index) + nest(path, position + 1) + "]"
            is PathSegment.Key -> "{\"" + escape(segment.name) + "\":" + nest(path, position + 1) + "}"
        }

    private fun escape(name: String) =
        buildString {
            for (c in name) {
                when {
                    c == '"' || c == '\\' -> append('\\').append(c)
                    c < ' ' -> append("\\u%04x".format(c.code))
                    else -> append(c)
                }
            }
        }

    @ParameterizedTest(name = "[{0}] is found next to its trimmed sibling")
    @ValueSource(strings = ["a ", "  ", " /x", " b"])
    fun `finds a key with outer whitespace and not its trimmed sibling`(key: String) {
        val text = "{\"" + key.trim() + "\":0,\"x\":1,\"" + key + "\":2}"
        val index = checkNotNull(KeyPaths.json(text, JsonDialect.STRICT))
        val path = listOf<PathSegment>(PathSegment.Key(key))
        val offset = text.lastIndexOf("\"" + key + "\"")
        val queries =
            listOf(
                KeyPathNotation.jq(path),
                KeyPathNotation.jsonPath(path),
                KeyPathNotation.pointer(path),
                KeyPathNotation.dotted(path),
            )
        for (query in queries) assertEquals(KeyPathFind.Found(offset), index.find(checkNotNull(query), 0), "$query")
    }

    @Test
    fun `the first index of a path is written with a dot in jq`() {
        val index = checkNotNull(KeyPaths.json("[{\"a\":1}]", JsonDialect.STRICT))
        assertEquals(KeyPathFind.Found(2), index.find(".[0].a", 0))
        assertEquals(KeyPathFind.Found(1), index.find(".[0]", 0))
    }

    @Test
    fun `a pointer index token must be canonical`() {
        val index = checkNotNull(KeyPaths.json("[1,2,3]", JsonDialect.STRICT))
        assertEquals(KeyPathFind.Found(3), index.find("/1", 0))
        assertEquals(KeyPathFind.NotFound("Not found: /+1"), index.find("/+1", 0))
        assertEquals(KeyPathFind.NotFound("Not found: /-"), index.find("/-", 0))
    }

    @Test
    fun `the first member with a duplicate key wins`() {
        val index = checkNotNull(KeyPaths.json("""{"a":1,"a":2,"b":{"c":1,"c":2}}""", JsonDialect.STRICT))
        assertEquals(KeyPathFind.Found(1), index.find(".a", 0))
        assertEquals(KeyPathFind.Found(18), index.find(".b.c", 0))
    }

    @Test
    fun `a scalar root has only the root query`() {
        val index = checkNotNull(KeyPaths.json("  42", JsonDialect.STRICT))
        assertEquals(KeyPathFind.Found(2), index.find(".", 0))
        assertEquals(KeyPathFind.NotFound("Not found: .a"), index.find(".a", 0))
    }

    @Test
    fun `a text without a value finds nothing`() {
        for (text in listOf("", "  ", "x")) {
            val index = checkNotNull(KeyPaths.json(text, JsonDialect.STRICT))
            val result = index.find(".", 0)
            assertTrue(result is KeyPathFind.NotFound && result.message.startsWith("Not found"), "[$text] gave $result")
        }
    }

    @Test
    fun `searches the line of JSON Lines that holds the caret`() {
        val text = "{\"a\":1}\n{\"a\":2}\n\n{\"b\":3}\n"
        val index = checkNotNull(KeyPaths.json(text, JsonDialect.LINES))
        val second = text.indexOf("{\"a\":2}")
        val third = text.indexOf("{\"b\"")
        assertEquals(KeyPathFind.Found(1), index.find(".a", 0))
        assertEquals(KeyPathFind.Found(second + 1), index.find(".a", second + 3))
        assertEquals(KeyPathFind.Found(second + 1), index.find(".a", second + 7))
        assertEquals(KeyPathFind.Found(second + 1), index.find(".a", second + 8))
        assertEquals(KeyPathFind.NotFound("Not found: .a"), index.find(".a", third + 2))
        assertEquals(KeyPathFind.Found(third + 1), index.find(".b", third + 2))
        assertEquals(KeyPathFind.Found(third + 1), index.find(".b", text.length))
        assertEquals(KeyPathFind.Found(third), index.find(".", third + 2))
    }

    @Test
    fun `a broken line is searched up to its error`() {
        val text = "{\"a\":1,\"b\":x}\n{\"c\":1}"
        val index = checkNotNull(KeyPaths.json(text, JsonDialect.LINES))
        assertEquals(KeyPathFind.Found(1), index.find(".a", 0))
        assertEquals(KeyPathFind.NotFound("Not found: .b"), index.find(".b", 0))
        assertEquals(KeyPathFind.Found(text.indexOf("\"c\"")), index.find(".c", text.length))
    }

    @Test
    fun `the first document is searched when the caret is before it`() {
        val text = "\uFEFF{\"a\":1}"
        val index = checkNotNull(KeyPaths.json(text, JsonDialect.STRICT))
        assertEquals(KeyPathFind.Found(2), index.find(".a", 0))
    }

    @Test
    fun `a blank text says the document has no value`() {
        val index = checkNotNull(KeyPaths.json(" ", JsonDialect.STRICT))
        assertEquals(KeyPathFind.NotFound("Not found: the document at the caret has no value"), index.find(".a", 0))
    }
}
