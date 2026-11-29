package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class KeyPathSiblingKeysTest {
    private fun json(text: String) = checkNotNull(KeyPaths.json(text, JsonDialect.STRICT))

    private fun yaml(text: String) = checkNotNull(KeyPaths.yaml(text))

    @Test
    fun `lists the other string keys of the object of the member starting at the offset`() {
        val text = """{"a":1,"b":{"z":1},"c":2}"""
        assertEquals(setOf("a", "c"), json(text).siblingKeys(text.indexOf("\"b\"")))
        assertEquals(setOf("b", "c"), json(text).siblingKeys(text.indexOf("\"a\"")))
        assertEquals(setOf("a", "b"), json(text).siblingKeys(text.indexOf("\"c\"")))
        assertEquals(emptySet<String>(), json(text).siblingKeys(text.indexOf("\"z\"")))
    }

    @Test
    fun `is empty where no member starts`() {
        val text = """{"a":1,"b":2}"""
        assertEquals(emptySet<String>(), json(text).siblingKeys(text.indexOf("\"b\"") + 1))
        assertEquals(emptySet<String>(), json(text).siblingKeys(0))
        assertEquals(emptySet<String>(), json("[1,2]").siblingKeys(3))
        assertEquals(emptySet<String>(), json("").siblingKeys(0))
    }

    @Test
    fun `leaves out alias and collection keys`() {
        val text = "&x a: 1\n*x : 2\n? [c]\n: 3\nb: 4\n"
        assertEquals(setOf("a"), yaml(text).siblingKeys(text.indexOf("b:")))
    }
}
