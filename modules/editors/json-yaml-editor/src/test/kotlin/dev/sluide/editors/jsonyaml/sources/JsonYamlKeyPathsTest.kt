package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.intelligence.KeyPathCopy
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathSource
import dev.sluide.editors.intelligence.KeyPathTarget
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonYamlKeyPathsTest {
    private fun lookup(
        source: KeyPathSource,
        name: String,
        text: String,
    ): KeyPathLookup = assertNotNull(source.index(Path.of(name), text) { false })

    private fun json(
        text: String,
        name: String = "a.json",
    ) = lookup(jsonKeyPathSource, name, text)

    private fun yaml(text: String) = lookup(yamlKeyPathSource, "a.yaml", text)

    private fun placeAfter(
        lookup: KeyPathLookup,
        text: String,
        marker: String,
    ): KeyPathPlace = assertNotNull(lookup.at(text.indexOf(marker) + marker.length - 1))

    private fun labels(place: KeyPathPlace) = place.crumbs.map { it.label }

    @Test
    fun `plain JSON has no prefix`() {
        val text = "{\"a\": 1}"

        assertNull(placeAfter(json(text), text, "1").prefix)
    }

    @Test
    fun `YAML with one document has no prefix and with two documents says which`() {
        val one = "a: 1\n"
        val two = "a: 1\n---\nb: 2\n"

        assertNull(placeAfter(yaml(one), one, "1").prefix)
        assertEquals("doc 2", placeAfter(yaml(two), two, "2").prefix)
        assertEquals("doc 1", placeAfter(yaml(two), two, "1").prefix)
    }

    @Test
    fun `JSON Lines says the line after a blank one`() {
        val text = "{\"a\":1}\n\n{\"b\":2}\n"

        assertEquals("line 3", placeAfter(json(text, "a.jsonl"), text, "2").prefix)
    }

    @Test
    fun `the root has one root crumb at the value start and all copies disabled`() {
        val text = "  {\"a\": 1}"

        val place = assertNotNull(json(text).at(2))

        assertEquals(listOf("root"), labels(place))
        assertEquals(2, place.crumbs.single().offset)
        assertEquals(listOf("jq / yq", "JSONPath", "JSON Pointer", "Dotted"), place.copies.map { it.label })
        assertEquals(4, place.copies.size)
        assertTrue(place.copies.all { it.text == null && it.disabledReason == "at the root" })
        assertNull(place.tooltip)
    }

    @Test
    fun `crumbs are the keys and indexes with the offsets of the ancestors`() {
        val text = "{\"a\": [1, {\"b\": 2}]}"

        val place = placeAfter(json(text), text, "2")

        assertEquals(listOf("a", "[1]", "b"), labels(place))
        assertEquals(listOf(1, text.indexOf("{\"b"), text.indexOf("\"b\"")), place.crumbs.map { it.offset })
    }

    @Test
    fun `control characters in a key are escaped`() {
        val text = "{\"x\\ny\\t\\r\\u0001\": 1}"

        assertEquals(listOf("x\\ny\\t\\r\\u0001"), labels(placeAfter(json(text), text, "1")))
    }

    @Test
    fun `a key of 41 characters is cut to 40 with an ellipsis and 40 stay whole`() {
        val forty = "k".repeat(40)
        val text = "{\"$forty\": {\"${forty}x\": 1}}"

        assertEquals(listOf(forty, "$forty…"), labels(placeAfter(json(text), text, "1")))
    }

    @Test
    fun `a cut never splits an escape`() {
        val text = "{\"" + "k".repeat(38) + "\\u0001z\": 7}"

        assertEquals(listOf("k".repeat(38) + "…"), labels(placeAfter(json(text), text, "7")))
    }

    @Test
    fun `a cut never splits a surrogate pair`() {
        val key = "k".repeat(39) + "😀" + "z"
        val text = "{\"$key\": 1}"

        assertEquals(listOf("k".repeat(39) + "…"), labels(placeAfter(json(text), text, "1")))
    }

    @Test
    fun `YAML keys that are not strings show as given and disable all copies`() {
        val text = "? [a, b]\n: 1\n"

        val place = placeAfter(yaml(text), text, "1")

        assertEquals(listOf("?"), labels(place))
        assertEquals(4, place.copies.size)
        assertTrue(place.copies.all { it.text == null && it.disabledReason == "a key that is not a string" })
        assertNull(place.tooltip)
    }

    @Test
    fun `an alias key shows as star name`() {
        val text = "x: &a k\n*a : 1\n"

        assertEquals(listOf("*a"), labels(placeAfter(yaml(text), text, "1")))
    }

    @Test
    fun `a long alias key is shown whole`() {
        val name = "a".repeat(45)
        val text = "x: &$name k\n*$name : 1\n"

        assertEquals(listOf("*$name"), labels(placeAfter(yaml(text), text, "1")))
    }

    @Test
    fun `the copies come in order with their labels and texts`() {
        val text = "{\"a\": {\"b c\": [5]}}"

        val place = placeAfter(json(text), text, "5")

        assertEquals(
            listOf(
                KeyPathCopy("jq / yq", ".a.\"b c\"[0]"),
                KeyPathCopy("JSONPath", "$.a['b c'][0]"),
                KeyPathCopy("JSON Pointer", "/a/b c/0"),
                KeyPathCopy("Dotted", "a.b c[0]"),
            ),
            place.copies,
        )
        assertEquals(".a.\"b c\"[0]", place.tooltip)
    }

    @Test
    fun `only Dotted is disabled for a key that dotted notation cannot express`() {
        val text = "{\"x][y\": 1}"

        val place = placeAfter(json(text), text, "1")

        assertEquals(
            listOf(null, null, null, "not expressible in this notation"),
            place.copies.map { it.disabledReason },
        )
        assertNull(place.copies.last().text)
        assertEquals(".\"x][y\"", place.tooltip)
    }

    @Test
    fun `find maps found and not found`() {
        val text = "{\"a\": {\"b\": 1}}"
        val lookup = json(text)

        assertEquals(KeyPathTarget.Found(text.indexOf("\"b\"")), lookup.find(".a.b", 0))
        assertEquals(KeyPathTarget.NotFound("Not found: .zz"), lookup.find(".a.zz", 0))
    }

    @Test
    fun `the JSON dialect comes from the path at each run`() {
        val text = "{\"a\":1}\n{\"b\":2}\n"

        assertEquals("line 2", placeAfter(json(text, "a.jsonl"), text, "2").prefix)
        assertNull(json(text, "a.json").at(text.indexOf("2")))
    }

    @Test
    fun `cancelled is passed on and a cancelled run gives no lookup`() {
        val text = "[" + "1,".repeat(5000) + "1]"
        var asked = 0

        val result = jsonKeyPathSource.index(Path.of("a.json"), text) { asked++ >= 0 }

        assertTrue(asked > 0, "cancelled was never asked")
        assertNull(result)
    }

    @Test
    fun `the YAML source passes cancelled on`() {
        val text = (1..5000).joinToString("\n") { "k$it: $it" }
        var asked = 0

        yamlKeyPathSource.index(Path.of("a.yaml"), text) { asked++ >= 0 }

        assertTrue(asked > 0, "cancelled was never asked")
    }
}
