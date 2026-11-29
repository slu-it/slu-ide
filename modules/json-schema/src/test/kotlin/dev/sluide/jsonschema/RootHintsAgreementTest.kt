package dev.sluide.jsonschema

import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonTrees
import dev.sluide.jsonyaml.RootHints
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/**
 * The hints read from the text of a text without a tree are the hints of its tree where it has one: the status and
 * the completion must not change their schema when a key is half typed. Duplicate keys are only a warning, so such a
 * text has a tree and the two must pick the same member.
 */
class RootHintsAgreementTest {
    @ParameterizedTest
    @ValueSource(
        strings = [
            "{\"\$schema\": \"./a.json\"}",
            "{\"\$schema\": \"./a.json\", \"\$schema\": \"./b.json\"}",
            "{\"\$schema\": \"./a.json\", \"\$schema\": 5}",
            "{\"\$schema\": 5, \"\$schema\": \"./b.json\"}",
            "{\"\$schema\": \"./a.json\", \"x\": {\"\$schema\": \"./b.json\"}}",
            "{\"\$schema\": \"./a.json\", \"\$schema\": null}",
            "{\"a\": 1}",
        ],
    )
    fun `the schema key of json is the one of the tree`(text: String) {
        val tree = JsonTrees.json(text, JsonDialect.STRICT) { false }.orEmpty().single()

        assertEquals(DocumentHints.of(tree).schemaKey, RootHints.json(text, JsonDialect.STRICT), text)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "apiVersion: v1\nkind: Pod\n",
            "kind: Service\napiVersion: v1\nkind: Pod\n",
            "apiVersion: v1\napiVersion: v2\nkind: Pod\n",
            "apiVersion: v1\napiVersion:\nkind: Pod\n",
            "apiVersion: v1\nkind: Pod\n---\nkind: Service\nkind: Job\napiVersion: batch/v1\n",
            "apiVersion: 5\nkind: Pod\n",
            "apiVersion: \"v1\"\nkind: 'Pod'\n",
        ],
    )
    fun `the api version and kind of yaml documents are those of the trees`(text: String) {
        val trees = JsonTrees.yaml(text) { false }.orEmpty()
        val expected = trees.map { DocumentHints.of(it).let { hints -> hints.apiVersion to hints.kind } }

        assertEquals(expected, RootHints.yaml(text), text)
    }
}
