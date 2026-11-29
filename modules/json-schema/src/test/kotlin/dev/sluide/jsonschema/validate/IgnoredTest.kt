package dev.sluide.jsonschema.validate

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Which errors are not held against a document: places of aliases, and what a merge key may bring. */
class IgnoredTest {
    private fun err(
        loc: List<String>,
        keyword: String,
        property: String? = null,
    ) = RawError(loc, emptyList(), keyword, property, { "" }, null, null)

    private val ignored = Ignored(setOf(listOf("a", "0")), setOf(listOf("m")))

    @Test
    fun `an error at an unknown place or below it is ignored, above or beside it is not`() {
        assertTrue(ignored.ignores(err(listOf("a", "0"), "type")))
        assertTrue(ignored.ignores(err(listOf("a", "0", "x"), "type")))
        assertFalse(ignored.ignores(err(listOf("a"), "type")))
        assertFalse(ignored.ignores(err(listOf("a", "1"), "type")))
        assertFalse(ignored.ignores(err(emptyList(), "type")))
    }

    @Test
    fun `nothing is ignored without unknown places`() {
        assertFalse(Ignored.NONE.ignores(err(listOf("a", "0"), "type")))
        assertFalse(Ignored.NONE.ignores(err(emptyList(), "type")))
    }

    @Test
    fun `required keys are not asked of an object with a merge key, but only of that object and only required`() {
        assertTrue(ignored.ignores(err(listOf("m"), "required", "image")))
        assertFalse(ignored.ignores(err(listOf("n"), "required", "image")))
        assertFalse(ignored.ignores(err(listOf("m"), "type")))
        assertFalse(ignored.ignores(err(listOf("m", "x"), "required", "image")))
    }

    @Test
    fun `the merge key itself is no unknown key, another key is`() {
        assertTrue(ignored.ignores(err(listOf("m"), "additionalProperties", "<<")))
        assertTrue(ignored.ignores(err(listOf("m"), "unevaluatedProperties", "<<")))
        assertFalse(ignored.ignores(err(listOf("m"), "additionalProperties", "other")))
        assertFalse(ignored.ignores(err(listOf("m"), "additionalProperties")))
        assertFalse(ignored.ignores(err(listOf("m"), "dependencies", "<<")))
        // an object without a merge key (every JSON object): "<<" is a key like any other
        assertFalse(ignored.ignores(err(listOf("n"), "additionalProperties", "<<")))
    }
}
