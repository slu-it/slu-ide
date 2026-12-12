package dev.sluide.cargo.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class SemVerTest {
    private fun v(text: String) = SemVer.parse(text)!!

    @ParameterizedTest
    @ValueSource(
        strings = [
            "0.0.0", "9.9.9", "10.20.30", "1.0.0-0", "1.0.0-9", "1.0.0-a", "1.0.0-z", "1.0.0-A", "1.0.0-Z", "1.0.0--",
            "1.0.0-rc.1", "1.0.0-a-b.c", "1.0.0+build", "1.0.0+0.9.a.Z-z", "1.0.0-rc.1+build", " 1.2.3 ",
            "1.2.123456789012345678", "1.0.0-a01", "1.0.0-0a", "1.0.0+01",
        ],
    )
    fun `parses a version`(text: String) {
        assertNotNull(SemVer.parse(text), text)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "1", "1.2", "1.2.3.4", "a.b.c", "1.2.x", "1.2.-3", "1.2.3-", "1.2.3-a..b", "1.2.3-a_b", "1.2.3-a/b",
            "1.2.3-a:b", "1.2.3-a@b", "1.2.3-a[b", "1.2.3-a`b", "1.2.3-a{b", "1.2.3-a b", "1.2.3+", "1.2.3+a..b",
            "1.2.3+a b", "1.2.3+a_b", "1.2.3-rc.1+", "1.2.99999999999999999999", "1.2.1234567890123456789",
            "01.0.0", "1.00.0", "1.0.00", "1.0.0-01",
            "1.0.0-00", "1.0.0-09", "1.0.0-a.01", "1..3", "/.0.0", ":.0.0", "1.0.0+é",
        ],
    )
    fun `refuses what is no version`(text: String) {
        assertNull(SemVer.parse(text), text)
    }

    @Test
    fun `reads the parts and drops the build metadata`() {
        val version = v("1.2.3-rc.1+build.7")
        assertEquals(SemVer(1, 2, 3, listOf("rc", "1")), version)
        assertTrue(version.isPreRelease)
        assertFalse(v("1.2.3+x").isPreRelease)
        assertEquals("1.2.3-rc.1", version.toString())
        assertEquals("1.2.3", v("1.2.3+x").toString())
    }

    @Test
    fun `orders by the semver precedence`() {
        val ascending =
            listOf(
                "0.9.9",
                "1.0.0-0",
                "1.0.0-1",
                "1.0.0-9",
                "1.0.0-10",
                "1.0.0-19",
                "1.0.0-1-",
                "1.0.0-alpha",
                "1.0.0-alpha.1",
                "1.0.0-alpha.beta",
                "1.0.0-beta",
                "1.0.0-beta.2",
                "1.0.0-beta.11",
                "1.0.0-rc.1",
                "1.0.0",
                "1.0.1",
                "1.1.0",
                "2.0.0",
                "10.0.0",
            ).map(::v)
        for (i in ascending.indices) {
            for (j in ascending.indices) {
                assertEquals(
                    i.compareTo(j).coerceIn(-1, 1),
                    ascending[i].compareTo(ascending[j]).coerceIn(-1, 1),
                    "$i $j",
                )
            }
        }
    }

    @Test
    fun `compares numeric identifiers as numbers and any larger than a long`() {
        assertTrue(v("1.0.0-beta.2") < v("1.0.0-beta.11"))
        assertTrue(v("1.0.0-99999999999999999999") < v("1.0.0-100000000000000000000"))
    }

    @Test
    fun `ignores the build metadata when comparing`() {
        assertEquals(0, v("1.0.0+a").compareTo(v("1.0.0+b")))
    }

    @Test
    fun `says whether two versions share major, minor and patch`() {
        assertTrue(v("1.2.3").hasSameCore(v("1.2.3-rc.1")))
        assertFalse(v("1.2.3").hasSameCore(v("2.2.3")))
        assertFalse(v("1.2.3").hasSameCore(v("1.3.3")))
        assertFalse(v("1.2.3").hasSameCore(v("1.2.4")))
    }
}
