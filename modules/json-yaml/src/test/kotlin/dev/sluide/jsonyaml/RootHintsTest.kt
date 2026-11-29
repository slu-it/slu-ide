package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration
import kotlin.test.Test

/** The hints of a text without a tree: the JSON `$schema` and the YAML `apiVersion` and `kind` per document. */
class RootHintsTest {
    private fun json(text: String) = RootHints.json(text, JsonDialect.STRICT)

    @Test
    fun `a schema key is found in a text that is not valid json`() {
        assertEquals("./s.json", json("{\"\$schema\": \"./s.json\", \"na\"}"))
        assertEquals("./s.json", json("{\"\$schema\": \"./s.json\", \"\"}"))
        assertEquals("./s.json", json("{\"\$schema\": \"./s.json\", \"a\": {"))
    }

    @Test
    fun `the schema key counts at depth one of the root object only`() {
        assertNull(json("{\"a\": {\"\$schema\": \"./s.json\"}}"))
        assertNull(json("[{\"\$schema\": \"./s.json\"}]"))
        assertNull(json("\"\$schema\": \"./s.json\""))
        assertNull(json("{\"a\": [\"\$schema\", \"./s.json\"]}"))
    }

    @Test
    fun `the last schema key wins as in the tree, null when its value is no closed string`() {
        assertEquals("./c.json", json("{\"\$schema\": 5, \"\$schema\": \"./b.json\", \"\$schema\": \"./c.json\"}"))
        assertNull(json("{\"\$schema\": \"./a.json\", \"\$schema\": 5}"))
        assertEquals("./b.json", json("{\"\$schema\": \"./a.json\", \"\$schema\": \"./b.json\"}"))
        assertNull(json("{\"\$schema\": 5, \"\$schema\": \"unclosed\n}"))
    }

    @Test
    fun `comments, escapes and a unclosed string are skipped`() {
        assertEquals("./s\"x.json", json("// c\n{/* \"\$schema\": \"no\" */ \"\$schema\" /* c */ : \"./s\\\"x.json\"}"))
        assertEquals("./s.json", json("{\"open: \n \"\$schema\": \"./s.json\"}"))
        assertEquals("./s.json", json("{\"\$schema\": \"./s.json\"}"))
    }

    @Test
    fun `json lines and a text without the key have none`() {
        assertNull(RootHints.json("{\"\$schema\": \"./s.json\"}", JsonDialect.LINES))
        assertNull(json(""))
        assertNull(json("{\"a\": 1}"))
        assertNull(json("{\"\$schema\""))
    }

    @Test
    fun `a deployment with a half typed key under spec keeps its api version and kind`() {
        val text = "apiVersion: apps/v1\nkind: Deployment\nspec:\n  ke"

        assertEquals(listOf("apps/v1" to "Deployment"), RootHints.yaml(text))
    }

    @ParameterizedTest
    @CsvSource(
        "'apiVersion: v1 # c', v1",
        "'apiVersion: \"v1\"', v1",
        "'apiVersion: ''v1''', v1",
        "'apiVersion:   v1  ', v1",
        "'apiVersion: |', ",
        "'apiVersion: &a v1', ",
        "'apiVersion:', ",
        "'  apiVersion: v1', ",
        "'# apiVersion: v1', ",
    )
    fun `the api version is a plain or quoted scalar at column zero`(
        line: String,
        expected: String?,
    ) {
        assertEquals(listOf(expected to null), RootHints.yaml(line + "\n"))
    }

    @Test
    fun `the last key of a document wins as in the tree and kind is read like api version`() {
        assertEquals(listOf("v1" to "Pod"), RootHints.yaml("kind: Service\napiVersion: v1\nkind: Pod\n"))
        assertEquals(listOf(null to null), RootHints.yaml("apiVersion: v1\napiVersion:\nkind: A\nkind: | x\n"))
    }

    @Test
    fun `each document is read on its own, also when the first one is broken`() {
        val text = "apiVersion: apps/v1\nkind: Deployment\nspec: [\n---\napiVersion: v1\nkind: Service\n"

        assertEquals(listOf("apps/v1" to "Deployment", "v1" to "Service"), RootHints.yaml(text))
    }

    @Test
    fun `documents split at an end marker and a leading separator opens the first`() {
        assertEquals(
            listOf("v1" to "A", "v2" to "B", "v3" to "C"),
            RootHints.yaml(
                "---\napiVersion: v1\nkind: A\n...\n---\napiVersion: v2\nkind: B\n---\napiVersion: v3\nkind: C",
            ),
        )
        assertEquals(listOf(null to null), RootHints.yaml(""))
    }

    @Test
    fun `huge and deep texts are read in linear time`() {
        val brackets = "{\"a\":".repeat(200_000) + "[".repeat(200_000)
        val lines = "x: 1\n".repeat(2_000_000) + "---\n".repeat(100_000)
        val limit = Duration.ofSeconds(20)

        assertNull(assertTimeoutPreemptively(limit, ThrowingSupplier { json(brackets) }))
        assertEquals(100_001, assertTimeoutPreemptively(limit, ThrowingSupplier { RootHints.yaml(lines).size }))
    }
}
