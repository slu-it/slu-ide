package dev.sluide.jsonschema.validate

import com.networknt.schema.Error
import com.networknt.schema.path.NodePath
import com.networknt.schema.path.PathType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.JsonNodeFactory

/** What we take from the library's errors. */
class RawErrorTest {
    private fun path(vararg steps: Any): NodePath {
        var path = NodePath(PathType.JSON_POINTER)
        for (step in steps) path = if (step is Int) path.append(step) else path.append(step.toString())
        return path
    }

    private fun builder() =
        Error
            .builder()
            .keyword("type")
            .instanceLocation(path("a", 3, "b"))
            .evaluationPath(path("properties", "a", "items", "type"))
            .messageSupplier { "library text" }

    @Test
    fun `an error gives its location and evaluation path as the names of their steps`() {
        val node = JsonNodeFactory.instance.stringNode("x")

        val raw = RawError.of(builder().instanceNode(node).schemaNode(node).build())

        assertEquals(listOf("a", "3", "b"), raw.loc)
        assertEquals(listOf("properties", "a", "items", "type"), raw.eval)
        assertEquals("type", raw.keyword)
        assertEquals("library text", raw.libraryMessage())
        assertEquals(node, raw.schemaNode)
        assertEquals(node, raw.instanceNode)
    }

    @Test
    fun `the root has no steps`() {
        val raw =
            RawError.of(
                Error
                    .builder()
                    .keyword("type")
                    .instanceLocation(path())
                    .evaluationPath(path())
                    .build(),
            )

        assertEquals(emptyList<String>(), raw.loc)
        assertEquals(emptyList<String>(), raw.eval)
    }

    @Test
    fun `the key of an error is its property, however it was given`() {
        val onProperty = builder().property("fromProperty").build()
        val inDetails = builder().details(mapOf("property" to "fromDetails")).build()
        val none = builder().build()

        assertEquals("fromProperty", RawError.of(onProperty).property)
        assertEquals("fromDetails", RawError.of(inDetails).property)
        assertNull(RawError.of(none).property)
    }

    @Test
    fun `the key is the details' property as text`() {
        assertEquals("d", RawError.keyOf(mapOf("property" to "d")))
        assertEquals("7", RawError.keyOf(mapOf("property" to 7)))
        assertNull(RawError.keyOf(mapOf("other" to "d")))
        assertNull(RawError.keyOf(emptyMap()))
        assertNull(RawError.keyOf(null))
    }

    @Test
    fun `an error is not a summary until it is made one`() {
        val raw = RawError.of(builder().build())

        assertEquals(false, raw.summary)
        assertEquals(true, raw.asSummary().summary)
        assertEquals(raw.loc, raw.asSummary().loc)
        assertEquals(raw.eval, raw.asSummary().eval)
        assertEquals("type", raw.asSummary().keyword)
    }

    @Test
    fun `a summary made for a group names the keyword that ends its path`() {
        val summary = RawError.summaryOf(listOf("a"), listOf("properties", "a", "anyOf"))

        assertEquals("anyOf", summary.keyword)
        assertEquals(listOf("a"), summary.loc)
        assertEquals(true, summary.summary)
        assertNull(summary.property)
    }
}
