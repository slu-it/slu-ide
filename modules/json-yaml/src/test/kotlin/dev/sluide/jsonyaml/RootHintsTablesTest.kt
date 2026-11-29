package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** The branches of [RootHints], one input each: where a `$schema` counts, what skips, how documents are told apart. */
class RootHintsTablesTest {
    companion object {
        private const val S = "\$schema"

        @JvmStatic
        fun jsonCases(): Stream<Arguments> =
            Stream.of(
                Arguments.of("{\"$S\":\"s\"}", "s"),
                Arguments.of("{\"$S\" : \"s\"}", "s"),
                Arguments.of("{\"$S\":/*c*/ \"s\"}", "s"),
                Arguments.of("{\"$S\" // c\n : \"s\"}", "s"),
                Arguments.of("{\"$S\" // c", null),
                Arguments.of("{\"$S\" /* unclosed", null),
                Arguments.of("{\"$S\"/**/:\"s\"}", "s"),
                Arguments.of("{\"$S\": // c", null),
                Arguments.of("{\"$S\": /* c", null),
                Arguments.of("{\"$S\": 5}", null),
                Arguments.of("// c\n{\"$S\":\"s\"}", "s"),
                Arguments.of("/* c */{\"$S\":\"s\"}", "s"),
                Arguments.of("/* unclosed {\"$S\":\"s\"}", null),
                Arguments.of("// {\"$S\":\"s\"}", null),
                Arguments.of("{\"a\": 1, \"$S\": \"s\"}", "s"),
                Arguments.of("{\"a\": 1 \"$S\": \"s\"}", null),
                Arguments.of("{\"a\": [1,2] \"$S\": \"s\"}", null),
                Arguments.of("{\"a\": {} \"$S\": \"s\"}", null),
                Arguments.of("{5 \"$S\": \"s\"}", null),
                Arguments.of("{[5] \"$S\": \"s\"}", "s"),
                Arguments.of("{5,\"$S\":\"s\"}", "s"),
                Arguments.of("{5\"$S\":\"s\"}", null),
                Arguments.of("{a:1,\"$S\":\"s\"}", "s"),
                Arguments.of("] {\"$S\": \"s\"}", "s"),
                Arguments.of("} {\"$S\": \"s\"}", "s"),
                Arguments.of("{\"a\": 1} {\"$S\": \"s\"}", null),
                Arguments.of("{\"a\": [1], \"$S\": \"s\"}", "s"),
                Arguments.of("{\"a\": {\"b\": 1}, \"$S\": \"s\"}", "s"),
                Arguments.of("{\"a\": {\"$S\": \"x\"}, \"$S\": \"s\"}", "s"),
                Arguments.of("[{\"$S\": \"s\"}]", null),
                Arguments.of("[\"$S\": \"s\"]", null),
                Arguments.of("{{\"$S\": \"s\"}}", null),
                Arguments.of("{[\"$S\": \"s\"]}", null),
                Arguments.of("{\"$S\" \"\" \"s\"}", null),
                Arguments.of("{\"$S\": \"x\\\r\"}", null),
                Arguments.of("{/* a *//* b */ \"$S\": \"s\"}", "s"),
                Arguments.of("[[], {\"$S\": \"s\"}]", null),
                Arguments.of("\"$S\": \"s\"", null),
                Arguments.of("{\"\\u0024schema\": \"s\"}", "s"),
                Arguments.of("{\"$S\": \"a\\\"b\"}", "a\"b"),
                Arguments.of("{\"$S\": \"unclosed\n}", null),
                Arguments.of("{\"$S\": \"x\\\n\"}", null),
                Arguments.of("{\"$S\": \"x\\", null),
                Arguments.of("{\"$S\": \"x\r\"}", null),
                Arguments.of("{\"x\\\"$S\": \"x\", \"$S\": \"s\"}", "s"),
                Arguments.of("{\"a\\\n\": 1, \"$S\": \"s\"}", null),
                Arguments.of("{\"a\" \"$S\": \"s\"}", null),
                Arguments.of("{\"$S\" \"$S\": \"s\"}", null),
                Arguments.of("{\"$S\" 5, \"$S\": \"s\"}", "s"),
                Arguments.of("{\"$S\": 5, \"$S\": \"s\"}", "s"),
                Arguments.of("{\"$S\": \"s\", \"$S\": 5}", null),
                Arguments.of("{\"$S\": \"a\", \"$S\": \"s\"}", "s"),
                Arguments.of("{\"$S\": \"a\", \"$S\": 5, \"x\": \"y\"}", null),
                Arguments.of("{\"$S\": \"a\", \"$S\": \"s\", \"x\": 1}", "s"),
                Arguments.of("{\"a\"", null),
                Arguments.of("{\"a", null),
                Arguments.of("", null),
                Arguments.of("{\"$S\": \"s\"", "s"),
            )

        @JvmStatic
        fun yamlCases(): Stream<Arguments> =
            Stream.of(
                Arguments.of("", listOf(null to null)),
                Arguments.of("a: 1\n", listOf(null to null)),
                Arguments.of("kind\napiVersion\n", listOf(null to null)),
                Arguments.of("apiVersion: 5\nkind: true\n", listOf(null to null)),
                Arguments.of("apiVersion: 1.5\nkind: ~\n", listOf(null to null)),
                Arguments.of("apiVersion: 0x1F\nkind: .inf\n", listOf(null to null)),
                Arguments.of("apiVersion: 5a\nkind: yes\n", listOf("5a" to "yes")),
                Arguments.of("apiVersion: \"5\"\nkind: 'true'\n", listOf("5" to "true")),
                Arguments.of("\uFEFFapiVersion: v1\nkind: Pod\nx: [\n", listOf("v1" to "Pod")),
                Arguments.of("abcd: x\nabcdefghij: y\n", listOf(null to null)),
                Arguments.of("apiVersion: v1\nkind: A\n", listOf("v1" to "A")),
                Arguments.of("apiVersion: v1\r\nkind: A\r\n", listOf("v1" to "A")),
                Arguments.of("apiVersionX: v1\nkinds: A\n", listOf(null to null)),
                Arguments.of("apiVersion:v1\nkind:A\n", listOf(null to null)),
                Arguments.of("apiVersion:\tv1\nkind:\tA\n", listOf("v1" to "A")),
                Arguments.of("xapiVersion: v1\nxkind: A\n", listOf(null to null)),
                Arguments.of("apiVersion: v1\napiVersion: v2\n", listOf("v2" to null)),
                Arguments.of("kind: A\nkind: B\n", listOf(null to "B")),
                Arguments.of("apiVersion:\napiVersion: v2\n", listOf("v2" to null)),
                Arguments.of("# c\n\n  # c\napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("%YAML 1.2\n---\napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("---\napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("--- # c\napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("---\t\napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("a: 1\n--- \napiVersion: v1\n", listOf(null to null, "v1" to null)),
                Arguments.of("a: 1\n---\t\napiVersion: v1\n", listOf(null to null, "v1" to null)),
                Arguments.of("a: 1\n---x\napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("a: 1\n----\napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("# c\n---\napiVersion: v1\n---\nkind: B\n", listOf("v1" to null, null to "B")),
                Arguments.of("---\n---\napiVersion: v1\n", listOf(null to null, "v1" to null)),
                Arguments.of("a: 1\n...\napiVersion: v1\n", listOf(null to null, "v1" to null)),
                Arguments.of("...\napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("a: 1\n... \napiVersion: v1\n", listOf("v1" to null)),
                Arguments.of("a: 1\n...\n...\napiVersion: v1\n", listOf(null to null, null to null, "v1" to null)),
                Arguments.of("a: 1\n...\n---\napiVersion: v1\n", listOf(null to null, "v1" to null)),
                Arguments.of("a: 1\n...\n\n---\n# c\napiVersion: v1\n", listOf(null to null, "v1" to null)),
                Arguments.of("apiVersion: v1\n---\n---\nkind: B\n", listOf("v1" to null, null to null, null to "B")),
                Arguments.of("apiVersion: v1 # c\nkind: A\t# c\n", listOf("v1" to "A")),
                Arguments.of("apiVersion: v1#x\n", listOf("v1#x" to null)),
                Arguments.of("apiVersion: '#'\nkind: \"#\"\n", listOf("#" to "#")),
                Arguments.of("apiVersion: # c\n", listOf(null to null)),
                Arguments.of("apiVersion: |\nkind: >\n", listOf(null to null)),
                Arguments.of("apiVersion: &a v1\nkind: *a\n", listOf(null to null)),
                Arguments.of("apiVersion: [v1]\nkind: {a: b}\n", listOf(null to null)),
                Arguments.of("apiVersion: !t v1\nkind: %x\n", listOf(null to null)),
                Arguments.of("apiVersion: @x\nkind: `x\n", listOf(null to null)),
                Arguments.of("apiVersion: ?x\nkind: #x\n", listOf(null to null)),
                Arguments.of("apiVersion: v1 x\nkind: A:B\n", listOf("v1 x" to "A:B")),
                Arguments.of("apiVersion: \"v1\"\nkind: 'A'\n", listOf("v1" to "A")),
                Arguments.of("apiVersion: \"a\\\"b\"\n", listOf("a\\\"b" to null)),
                Arguments.of("apiVersion: \"a\\\\\"\n", listOf("a\\\\" to null)),
                Arguments.of("kind: 'a''b'\n", listOf(null to "a''b")),
                Arguments.of("kind: 'a\\'\n", listOf(null to "a\\")),
                Arguments.of("kind: ''\napiVersion: \"\"\n", listOf(null to null)),
                Arguments.of("kind: 'unclosed\napiVersion: \"unclosed\n", listOf(null to null)),
                Arguments.of("kind: 'a'''\n", listOf(null to "a''")),
                Arguments.of("kind: \"a\" # c\n", listOf(null to "a")),
                Arguments.of("kind: 'a' # c\n", listOf(null to "a")),
                Arguments.of("kind: \"a\"\"\n", listOf(null to "a")),
                Arguments.of("kind: \"unclosed \\\"\n", listOf(null to null)),
                Arguments.of("kind: 'x''\n", listOf(null to null)),
                Arguments.of("  apiVersion: v1\n\tkind: A\n", listOf(null to null)),
                Arguments.of("a:\n  apiVersion: v1\n", listOf(null to null)),
            )
    }

    @ParameterizedTest
    @MethodSource("jsonCases")
    fun `the schema key of a json text`(
        text: String,
        expected: String?,
    ) {
        assertEquals(expected, RootHints.json(text, JsonDialect.JSONC), text)
    }

    @ParameterizedTest
    @MethodSource("yamlCases")
    fun `the api version and kind of the documents of a yaml text`(
        text: String,
        expected: List<Pair<String?, String?>>,
    ) {
        assertEquals(expected, RootHints.yaml(text), text)
    }
}
