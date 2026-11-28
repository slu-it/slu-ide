package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import java.time.Duration

class YamlKeyPathHostileTest {
    private fun <T> timed(
        limit: Duration,
        block: () -> T,
    ): T = assertTimeoutPreemptively(limit, ThrowingSupplier { block() })

    @Test
    fun `does not expand an alias bomb`() {
        val text =
            buildString {
                append("a: &a [x, x, x, x, x, x, x, x, x]\n")
                for ((previous, name) in "abcdefghi".zipWithNext()) {
                    val refs = List(9) { "*$previous" }.joinToString(", ")
                    append("$name: &$name [$refs]\n")
                }
            }
        val index = timed(Duration.ofSeconds(5)) { checkNotNull(KeyPaths.yaml(text)) }
        assertEquals(1, index.documents)
        assertEquals(KeyPathFind.Found(text.indexOf("i:")), index.find(".i", 0))
        assertEquals(".i[0]", KeyPathNotation.jq(index.at(text.indexOf("*h"))!!.segments))
    }

    @Test
    fun `indexes 200000 flow sequences on one line in linear time`() {
        val text = "[" + "[1],".repeat(200_000) + "]"
        val index = timed(Duration.ofSeconds(10)) { checkNotNull(KeyPaths.yaml(text)) }
        assertEquals(
            listOf<PathSegment>(PathSegment.Index(199_999), PathSegment.Index(0)),
            index.at(text.length - 3)?.segments,
        )
    }

    @Test
    fun `indexes 100000 nested flow sequences up to the depth limit`() {
        val text = "[".repeat(100_000)
        val index = timed(Duration.ofSeconds(20)) { checkNotNull(KeyPaths.yaml(text)) }
        assertEquals(199, index.at(199)?.segments?.size)
        assertEquals(null, index.at(200_000))
    }

    // Round 1 checks a 20 MB scalar through the same SnakeYAML stream (YamlSyntaxErrorsTest); the builder adds O(1) per
    // scalar, and 20 MB took 20 s and starved the 768 MB workers of the mutation run.
    @Test
    fun `indexes a 2 MB scalar`() {
        val text = "a: " + "x".repeat(2_000_000)
        val index = timed(Duration.ofSeconds(30)) { checkNotNull(KeyPaths.yaml(text)) }
        assertEquals(listOf<PathSegment>(PathSegment.Key("a")), index.at(1_000_000)?.segments)
    }

    private fun usedHeap(): Long {
        repeat(3) { System.gc() }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    }

    @Test
    fun `keeps a few dozen bytes per node`() {
        // 300 000 items of three nodes each, plus the root, with the same two keys: one key object per name, not per member
        val text = "- {a: 0, b: 1}\n".repeat(300_000)
        val before = usedHeap()
        val index = timed(Duration.ofSeconds(30)) { checkNotNull(KeyPaths.yaml(text)) }
        val after = usedHeap()
        val perNode = (after - before) / 900_001
        // the table is 6 ints per node and the key list a reference; a key object per member would add about 48 bytes per node
        assertTrue(perNode < 60, "$perNode bytes per node")
        assertEquals(
            listOf<PathSegment>(PathSegment.Index(299_999), PathSegment.Key("b")),
            index.at(text.length - 4)?.segments,
        )
    }

    @Test
    fun `indexes an 8 MiB Kubernetes-like multi-document text`() {
        val document =
            """
            apiVersion: apps/v1
            kind: Deployment
            metadata:
              name: web
              labels: {app: web, tier: "front"}
            spec:
              replicas: 3
              template:
                spec:
                  containers:
                    - name: web
                      image: "nginx:1.25"
                      args: ["--a", "--b"]
                      env:
                        - name: A
                          value: "1"
                      script: |
                        echo one
                        echo two
            ---

            """.trimIndent()
        val text = buildString { while (length < 8 * 1024 * 1024) append(document).append('\n') }
        val index = timed(Duration.ofSeconds(30)) { checkNotNull(KeyPaths.yaml(text)) }
        val last = text.lastIndexOf("image:")
        val found = checkNotNull(index.at(last + 10))
        assertEquals(Regex("apiVersion:").findAll(text).count() - 1, found.document)
        assertEquals(
            ".spec.template.spec.containers[0].image",
            KeyPathNotation.jq(found.segments),
        )
    }
}
