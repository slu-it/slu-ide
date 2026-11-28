package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

class KeyPathNotationTest {
    class Case(
        val path: List<PathSegment>,
        val jq: String,
        val jsonPath: String,
        val pointer: String,
        val dotted: String?,
    ) {
        override fun toString() = jq
    }

    companion object {
        private fun k(name: String) = PathSegment.Key(name)

        private fun i(index: Int) = PathSegment.Index(index)

        private fun case(
            path: List<PathSegment>,
            jq: String,
            jsonPath: String,
            pointer: String,
            dotted: String?,
        ) = Arguments.of(Case(path, jq, jsonPath, pointer, dotted))

        @JvmStatic
        fun cases(): Stream<Arguments> =
            Stream.of(
                case(listOf(k("spec")), ".spec", "$.spec", "/spec", "spec"),
                case(
                    listOf(k("spec"), k("containers"), i(1), k("image")),
                    ".spec.containers[1].image",
                    "$.spec.containers[1].image",
                    "/spec/containers/1/image",
                    "spec.containers[1].image",
                ),
                case(listOf(i(0), k("a")), ".[0].a", "$[0].a", "/0/a", "[0].a"),
                case(listOf(k("_a1"), k("B")), "._a1.B", "$._a1.B", "/_a1/B", "_a1.B"),
                case(listOf(k("a.b")), ".\"a.b\"", "$['a.b']", "/a.b", "[a.b]"),
                case(listOf(k("x"), k("a.b"), k("c")), ".x.\"a.b\".c", "$.x['a.b'].c", "/x/a.b/c", "x[a.b].c"),
                case(listOf(k("x/y")), ".\"x/y\"", "$['x/y']", "/x~1y", "x/y"),
                case(listOf(k("~")), ".\"~\"", "$['~']", "/~0", "~"),
                case(listOf(k("~1")), ".\"~1\"", "$['~1']", "/~01", "~1"),
                case(listOf(k("it's")), ".\"it's\"", "$['it\\'s']", "/it's", "it's"),
                case(listOf(k("say \"hi\"")), ".\"say \\\"hi\\\"\"", "$['say \"hi\"']", "/say \"hi\"", "say \"hi\""),
                case(
                    listOf(k("back\\slash")),
                    ".\"back\\\\slash\"",
                    "$['back\\\\slash']",
                    "/back\\slash",
                    "back\\slash",
                ),
                case(listOf(k("")), ".\"\"", "$['']", "/", "[]"),
                case(listOf(k("a"), k("")), ".a.\"\"", "$.a['']", "/a/", "a[]"),
                case(listOf(k("0")), ".\"0\"", "$['0']", "/0", "0"),
                case(listOf(i(0)), ".[0]", "$[0]", "/0", "[0]"),
                case(listOf(k("größe"), k("日本")), ".\"größe\".\"日本\"", "$['größe']['日本']", "/größe/日本", "größe.日本"),
                case(listOf(k("a b")), ".\"a b\"", "$['a b']", "/a b", "a b"),
                case(listOf(k("1a")), ".\"1a\"", "$['1a']", "/1a", "1a"),
                case(
                    listOf(k("l1\nl2\t\u0001")),
                    ".\"l1\\nl2\\t\\u0001\"",
                    "$['l1\\nl2\\t\\u0001']",
                    "/l1\nl2\t\u0001",
                    "l1\nl2\t\u0001",
                ),
                case(listOf(k("\$ref"), k("a")), ".\"\$ref\".a", "$['\$ref'].a", "/\$ref/a", "[\$ref].a"),
                case(listOf(k("a"), k("\$ref")), ".a.\"\$ref\"", "$.a['\$ref']", "/a/\$ref", "a.\$ref"),
                case(listOf(k("/p")), ".\"/p\"", "$['/p']", "/~1p", "[/p]"),
                case(listOf(k("a "), k(" b")), ".\"a \".\" b\"", "$['a '][' b']", "/a / b", "[a ][ b]"),
                case(listOf(k(" /x")), ".\" /x\"", "$[' /x']", "/ ~1x", "[ /x]"),
                case(listOf(k("  ")), ".\"  \"", "$['  ']", "/  ", "[  ]"),
                case(listOf(k("x][y")), ".\"x][y\"", "$['x][y']", "/x][y", null),
                case(listOf(k("a].b"), k("c")), ".\"a].b\".c", "$['a].b'].c", "/a].b/c", null),
                case(listOf(k("a[0]")), ".\"a[0]\"", "$['a[0]']", "/a[0]", "[a[0]]"),
                case(listOf(k("a]b")), ".\"a]b\"", "$['a]b']", "/a]b", "[a]b]"),
                case(listOf(k("a"), k("/p")), ".a.\"/p\"", "$.a['/p']", "/a/~1p", "a./p"),
                case(
                    listOf(k("c\r\b\u000cz")),
                    ".\"c\\r\\b\\fz\"",
                    "$['c\\r\\b\\fz']",
                    "/c\r\b\u000cz",
                    "c\r\b\u000cz",
                ),
            )
    }

    @ParameterizedTest
    @MethodSource("cases")
    fun `writes the four notations`(case: Case) {
        assertEquals(
            listOf(case.jq, case.jsonPath, case.pointer, case.dotted),
            listOf(
                KeyPathNotation.jq(case.path),
                KeyPathNotation.jsonPath(case.path),
                KeyPathNotation.pointer(case.path),
                KeyPathNotation.dotted(case.path),
            ),
        )
    }

    @ParameterizedTest(name = "{0} is a shorthand name: {1}")
    @CsvSource(
        "A,true",
        "Z,true",
        "a,true",
        "z,true",
        "_,true",
        "x0,true",
        "x9,true",
        "xA,true",
        "xZ,true",
        "xa,true",
        "xz,true",
        "x_,true",
        "@,false",
        "[,false",
        "`,false",
        "{,false",
        "0,false",
        "x/,false",
        "x:,false",
        "x@,false",
        "x[,false",
        "x`,false",
        "x{,false",
        "x-,false",
    )
    fun `uses the dot form only for names of letters, digits and underscores`(
        name: String,
        shorthand: Boolean,
    ) {
        assertEquals(if (shorthand) ".$name" else ".\"$name\"", KeyPathNotation.jq(listOf(k(name))))
        assertEquals(if (shorthand) "$.$name" else "$['$name']", KeyPathNotation.jsonPath(listOf(k(name))))
    }

    @Test
    fun `an empty path has no notation`() {
        assertNull(KeyPathNotation.jq(emptyList()))
        assertNull(KeyPathNotation.jsonPath(emptyList()))
        assertNull(KeyPathNotation.pointer(emptyList()))
        assertNull(KeyPathNotation.dotted(emptyList()))
    }

    @Test
    fun `a key that is not a string has no notation`() {
        val path = listOf(k("a"), PathSegment.Key("?", isString = false), i(0))
        assertNull(KeyPathNotation.jq(path))
        assertNull(KeyPathNotation.jsonPath(path))
        assertNull(KeyPathNotation.pointer(path))
        assertNull(KeyPathNotation.dotted(path))
    }

    private fun k(name: String) = PathSegment.Key(name)

    private fun i(index: Int) = PathSegment.Index(index)
}
