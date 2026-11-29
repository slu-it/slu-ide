package dev.sluide.jsonyaml

import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

/** `duplicate-key` and `undefined-alias`, and what an anchor changes in their findings. */
class YamlKeysAndAliasesTest {
    private fun check(text: String) = YamlChecks.check(text)

    private fun List<Finding>.where() = map { "${it.code}@${it.start}-${it.end}" }

    @Test
    fun `a key twice in one mapping marks the second with the exact message`() {
        val findings = check("a: 1\nb: 2\na: 3\n")
        assertEquals(listOf("duplicate-key@10-11"), findings.where())
        assertEquals(FindingSeverity.ERROR, findings.single().severity)
        assertEquals(
            "Duplicate key \"a\": YAML does not allow it, and kubectl and go-yaml refuse the file.",
            findings.single().message,
        )
        assertEquals(emptyList(), findings.single().fixes)
    }

    @Test
    fun `every occurrence after the first is marked`() {
        assertEquals(listOf("duplicate-key@5-6", "duplicate-key@10-11"), check("a: 1\na: 2\na: 3\n").where())
    }

    @ParameterizedTest(name = "{0} is a duplicate: {1}")
    @MethodSource("identities")
    fun `key identity`(
        text: String,
        duplicate: Boolean,
    ) {
        val codes = check(text).map { it.code }
        assertEquals(if (duplicate) listOf("duplicate-key") else emptyList(), codes, text)
    }

    @Test
    fun `nested mappings keep their own keys`() {
        assertEquals(emptyList(), check("a:\n  x: 1\nb:\n  x: 2\n").where())
        assertEquals(listOf("duplicate-key@12-13"), check("a:\n  x: 1\n  x: 2\n").where())
    }

    @Test
    fun `flow mappings are checked and are separate from their parents`() {
        assertEquals(emptyList(), check("a: {a: 1}\n").where())
        assertEquals(listOf("duplicate-key@7-8"), check("{a: 1, a: 2}").where())
    }

    @Test
    fun `a sequence item that is a mapping has its own keys`() {
        assertEquals(emptyList(), check("- a: 1\n- a: 2\n").where())
        assertEquals(listOf("duplicate-key@16-17"), check("- a: 1\n  b: 1\n  a: 2\n").where())
    }

    @Test
    fun `collection and alias keys are skipped`() {
        assertEquals(emptyList(), check("? [1]\n: x\n? [1]\n: y\n").where())
        assertEquals(emptyList(), check("? {a: 1}\n: x\n? {a: 1}\n: y\n").where())
        assertEquals(emptyList(), check("&k a: 1\nb: *k\n*k : 2\n*k : 3\n").where())
    }

    @Test
    fun `a value that is a collection does not shift keys and values`() {
        assertEquals(listOf("duplicate-key@20-21"), check("a: [1, 2]\nb: {x: 1}\na: 3\n").where())
    }

    @Test
    fun `the key in the message is escaped and cut to 60 characters`() {
        val long = "k".repeat(70)
        assertEquals(
            "Duplicate key \"${"k".repeat(60)}…\": YAML does not allow it, and kubectl and go-yaml refuse the file.",
            check("$long: 1\n$long: 2\n").single().message,
        )
        assertEquals(
            "Duplicate key \"a\\nb\": YAML does not allow it, and kubectl and go-yaml refuse the file.",
            check("\"a\\nb\": 1\n\"a\\nb\": 2\n").single().message,
        )
    }

    @Test
    fun `findings before a syntax error stay`() {
        val findings = check("a: 1\na: 2\nb: [\n")
        assertEquals(listOf("duplicate-key", "syntax"), findings.map { it.code })
    }

    @Test
    fun `an alias without an earlier anchor is an error on the alias`() {
        val findings = check("a: *x\n")
        assertEquals(listOf("undefined-alias@3-5"), findings.where())
        assertEquals(FindingSeverity.ERROR, findings.single().severity)
        assertEquals("No anchor &x before this alias in the document.", findings.single().message)
    }

    @Test
    fun `anchors on scalars, mappings and sequences define aliases`() {
        assertEquals(emptyList(), check("a: &s 1\nb: &m {x: 1}\nc: &q [1]\nd: [*s, *m, *q]\n").where())
        assertEquals(emptyList(), check("a: &x\n  b: 1\nc: *x\n").where())
    }

    @Test
    fun `an alias before its anchor in the same document is undefined`() {
        assertEquals(listOf("undefined-alias@3-5", "unused-anchor@9-11"), check("a: *x\nb: &x 1\n").where())
    }

    @Test
    fun `an anchor of the previous document does not define an alias`() {
        assertEquals(listOf("unused-anchor@3-5", "undefined-alias@15-17"), check("a: &x 1\n---\nb: *x\n").where())
        assertEquals(2, check("a: &x 1\n...\n---\nb: *x\n").size)
    }

    @Test
    fun `an alias is checked against the anchors of its own document`() {
        assertEquals(listOf("unused-anchor@3-5"), check("a: &x 1\n---\nb: &x 2\nc: *x\n").where())
    }

    @Test
    fun `a billion laughs bomb is checked fast and without expansion`() {
        val lines = StringBuilder("a: &a [\"lol\",\"lol\",\"lol\",\"lol\",\"lol\",\"lol\",\"lol\",\"lol\",\"lol\"]\n")
        var previous = "a"
        for (name in 'b'..'i') {
            lines.append("$name: &$name [${List(9) { "*$previous" }.joinToString(",")}]\n")
            previous = name.toString()
        }
        val findings = assertTimeoutPreemptively(Duration.ofSeconds(5)) { check(lines.toString()) }
        // only the last anchor, &i, has no alias
        assertEquals(listOf("unused-anchor"), findings.map { it.code })
        assertEquals("Anchor &i is never used.", findings.single().message)
    }

    companion object {
        @JvmStatic
        fun identities() =
            listOf(
                Arguments.of("a: 1\n\"a\": 2\n", true),
                Arguments.of("a: 1\n'a': 2\n", true),
                Arguments.of("1: x\n\"1\": y\n", false),
                Arguments.of("1: x\n1: y\n", true),
                Arguments.of("1: x\n01: y\n", false),
                Arguments.of("true: x\n\"true\": y\n", false),
                Arguments.of("true: x\ntrue: y\n", true),
                Arguments.of("true: x\nTrue: y\n", false),
                Arguments.of("~: x\nnull: y\n", false),
                Arguments.of("~: x\n~: y\n", true),
                Arguments.of("1.5: x\n1.5: y\n", true),
                Arguments.of("1.5: x\n\"1.5\": y\n", false),
                Arguments.of("~: x\n\"~\": y\n", false),
                Arguments.of("null: x\n\"null\": y\n", false),
                Arguments.of("!!str 1: x\n\"1\": y\n", true),
                Arguments.of("!!str 1: x\n1: y\n", false),
                Arguments.of("!!int 1: x\n\"1\": y\n", false),
                Arguments.of("!!int 1: x\n!!int 1: y\n", true),
                Arguments.of("! 1: x\n\"1\": y\n", true),
                Arguments.of("0x10: x\n\"0x10\": y\n", false),
                Arguments.of("0o7: x\n\"0o7\": y\n", false),
                Arguments.of("\"a b\": x\n\"a\\x20b\": y\n", true),
                Arguments.of("<<: {a: 1}\n<<: {b: 1}\n", false),
                Arguments.of("a: 1\nb: 1\n", false),
            )
    }
}
