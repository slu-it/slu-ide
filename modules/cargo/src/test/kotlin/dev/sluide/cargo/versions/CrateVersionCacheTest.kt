package dev.sluide.cargo.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CrateVersionCacheTest {
    private val found = IndexAnswer.Found(listOf(IndexVersion("1.0.0", false)))

    @Test
    fun `knows nothing before a check`() {
        assertNull(CrateVersionCache().get("serde"))
    }

    @Test
    fun `returns what was put`() {
        val cache = CrateVersionCache()
        cache.put(mapOf("serde" to found, "gone" to IndexAnswer.Unknown))
        assertEquals(found, cache.get("serde"))
        assertEquals(IndexAnswer.Unknown, cache.get("gone"))
        assertNull(cache.get("other"))
    }

    @Test
    fun `a later answer replaces an earlier one and keeps the other crates`() {
        val cache = CrateVersionCache()
        cache.put(mapOf("serde" to found, "keep" to found))
        cache.put(mapOf("serde" to IndexAnswer.Failed("Could not reach index.crates.io")))
        assertEquals(IndexAnswer.Failed("Could not reach index.crates.io"), cache.get("serde"))
        assertEquals(found, cache.get("keep"))
    }

    @Test
    fun `clear forgets everything`() {
        val cache = CrateVersionCache()
        cache.put(mapOf("serde" to found))
        cache.clear()
        assertNull(cache.get("serde"))
    }
}
