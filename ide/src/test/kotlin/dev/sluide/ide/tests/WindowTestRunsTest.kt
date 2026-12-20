package dev.sluide.ide.tests

import dev.sluide.testruns.SourceSide
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowTestRunsTest {
    @Test
    fun `a source's side is the side of its tab, none without a tab`() {
        assertEquals(SourceSide.RIGHT, sourceSide(true))
        assertEquals(SourceSide.LEFT, sourceSide(false))
        assertEquals(null, sourceSide(null))
    }

    @Test
    fun `the Tests tab opens on the right unless the source is there`() {
        assertTrue(opensOnRight(null))
        assertTrue(opensOnRight(SourceSide.LEFT))
        assertFalse(opensOnRight(SourceSide.RIGHT))
    }

    @Test
    fun `all files are saved, even after one that fails, and the result says whether all worked`() {
        val a = Path.of("a.rs")
        val b = Path.of("b.rs")
        val c = Path.of("c.rs")
        val saved = ArrayList<Path>()

        val result =
            saveAll(listOf(a, b, c)) {
                saved.add(it)
                it != b
            }

        assertEquals(listOf(a, b, c), saved)
        assertFalse(result)
        assertTrue(saveAll(listOf(a, b)) { true })
        assertTrue(saveAll(emptyList()) { false })
    }
}
