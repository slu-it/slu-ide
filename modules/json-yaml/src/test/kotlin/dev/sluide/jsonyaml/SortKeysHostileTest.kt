package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import java.time.Duration

/** Input made to hurt: deep nesting, big files and aliases. */
class SortKeysHostileTest {
    private fun <T> timed(
        seconds: Long,
        block: () -> T,
    ): T = assertTimeoutPreemptively(Duration.ofSeconds(seconds), ThrowingSupplier { block() })

    @Test
    fun `sorts 100000 nested objects without a stack overflow`() {
        val n = 100_000
        val text = "{\"b\": 1, \"a\": ".repeat(n) + "0" + "}".repeat(n)
        val outcome = timed(30) { SortKeys.json(text, JsonDialect.STRICT, null, 0) } as FormatOutcome.Changed
        // booleans, so that a failure does not print megabytes
        assertTrue(outcome.text == "{\"a\": ".repeat(n) + "0" + ", \"b\": 1}".repeat(n))
    }

    @Test
    fun `an already sorted 100000 deep nesting is unchanged`() {
        val n = 100_000
        val text = "{\"a\": ".repeat(n) + "0" + "}".repeat(n)
        assertEquals(FormatOutcome.Unchanged, timed(30) { SortKeys.json(text, JsonDialect.STRICT, null, 0) })
    }

    @Test
    fun `sorts 100000 nested arrays holding an object`() {
        val n = 100_000
        val text = "[".repeat(n) + "{\"b\":1,\"a\":2}" + "]".repeat(n)
        val outcome = timed(30) { SortKeys.json(text, JsonDialect.STRICT, null, 0) } as FormatOutcome.Changed
        assertTrue(outcome.text == "[".repeat(n) + "{\"a\":2,\"b\":1}" + "]".repeat(n))
    }

    @Test
    fun `sorts an 8 MiB array of objects in time`() {
        val item = "{\"v\":\"" + "x".repeat(40) + "\",\"k\":0}"
        val text =
            buildString { while (length < 8 * 1024 * 1024) append(if (isEmpty()) "[" else ",").append(item) } + "]"
        val outcome = timed(10) { SortKeys.json(text, JsonDialect.STRICT, null, 0) } as FormatOutcome.Changed
        assertTrue(outcome.text.startsWith("[{\"k\":0,\"v\":\"xxxx"))
        assertEquals(text.length, outcome.text.length)
    }

    @Test
    fun `sorts one object with 200000 members in time`() {
        val text = (200_000 downTo 1).joinToString(",", "{", "}") { "\"k$it\":$it" }
        val outcome = timed(10) { SortKeys.json(text, JsonDialect.STRICT, null, 0) } as FormatOutcome.Changed
        assertTrue(outcome.text.startsWith("{\"k1\":1,\"k2\":2,\"k3\":3"))
        assertEquals(text.length, outcome.text.length)
    }

    @Test
    fun `many comments in one gap do not slow it down`() {
        val text = "{\"b\":1 " + "/**/ ".repeat(200_000) + ", \"a\": 2}"
        val outcome = timed(10) { SortKeys.json(text, JsonDialect.JSONC, null, 0) }
        assertTrue(outcome is FormatOutcome.Changed)
    }

    @Test
    fun `refuses 100000 nested YAML flow sequences at the depth limit quickly`() {
        val text = "[".repeat(100_000)
        val outcome = timed(20) { SortKeys.yaml(text, null, 0) }
        assertEquals(FormatOutcome.Refused("The text is nested deeper than 200 levels."), outcome)
    }

    @Test
    fun `does not expand a YAML alias bomb in the re-check`() {
        val text =
            buildString {
                append("y: 1\n")
                append("a: &a [x, x, x, x, x, x, x, x, x]\n")
                for ((previous, name) in "abcdefghi".zipWithNext()) {
                    val refs = List(9) { "*$previous" }.joinToString(", ")
                    append("$name: &$name [$refs]\n")
                }
            }
        val outcome = timed(5) { SortKeys.yaml(text, null, 0) } as FormatOutcome.Changed
        assertTrue(outcome.text.startsWith("a: &a [x, x") && outcome.text.endsWith("y: 1\n"))
    }

    @Test
    fun `sorts an 8 MiB Kubernetes-like multi-document YAML text in time`() {
        val document =
            """
            spec:
              template:
                spec:
                  containers:
                    - name: web
                      image: "nginx:1.25"
                      args: ["--b", "--a"]
                      env:
                        - value: "1"
                          name: A
                      script: |
                        echo one
                        echo two
            metadata:
              name: web
              labels: {tier: "front", app: web}
            kind: Deployment
            apiVersion: apps/v1
            ---

            """.trimIndent()
        val text = buildString { while (length < 8 * 1024 * 1024) append(document).append('\n') }
        val outcome = timed(10) { SortKeys.yaml(text, null, 0) } as FormatOutcome.Changed
        assertTrue(
            outcome.text.startsWith(
                "apiVersion: apps/v1\nkind: Deployment\nmetadata:\n  labels: {app: web, tier: \"front\"}",
            ),
        )
        assertEquals(text.length, outcome.text.length)
    }

    @Test
    fun `sorts one YAML mapping with 200000 members in time`() {
        val text = (200_000 downTo 1).joinToString("") { "k$it: $it\n" }
        val outcome = timed(10) { SortKeys.yaml(text, null, 0) } as FormatOutcome.Changed
        assertTrue(outcome.text.startsWith("k1: 1\nk2: 2\nk3: 3\n"))
        assertEquals(text.length, outcome.text.length)
    }
}
