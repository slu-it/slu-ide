package dev.sluide.cargo.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.ByteArrayInputStream

class VersionHintsTest {
    private fun fixture(crate: String): List<IndexVersion> {
        val bytes = javaClass.getResourceAsStream("/crates-index/$crate")!!.readAllBytes()
        val answer = CratesIndex { IndexResponse(200, ByteArrayInputStream(bytes)) }.versions(listOf(crate)) { false }
        return (answer.getValue(crate) as IndexAnswer.Found).versions
    }

    private fun dependency(requirement: String) = CrateDependency("k", "k", requirement, 0, requirement.length)

    private fun hint(
        requirement: String,
        versions: List<IndexVersion>,
    ) = VersionHints.hint(dependency(requirement), versions)

    private fun list(vararg versions: String) = versions.map { IndexVersion(it.removeSuffix("!"), it.endsWith("!")) }

    @Test
    fun `gives no hint when the newest itoa version matches`() {
        assertNull(hint("1.0", fixture("itoa")))
        assertNull(hint("1.0.5", fixture("itoa")))
        assertNull(hint("*", fixture("itoa")))
    }

    @Test
    fun `names the newest and the newest matching version of itoa`() {
        assertEquals(
            VersionHint(
                "1.0.19",
                "0.4.8",
                "Newer version 1.0.19 available (0.4.8 is the newest that matches \"0.4\")",
                "Update to 1.0.19",
                "1.0",
            ),
            hint("0.4", fixture("itoa")),
        )
    }

    @Test
    fun `skips a yanked newest version of serde`() {
        // serde's 1.0.229 is yanked, 1.0.230 is not
        assertNull(hint("1.0.230", fixture("serde")))
        assertEquals("1.0.230", hint("0.9", fixture("serde"))?.newest)
        assertEquals("0.9.15", hint("0.9", fixture("serde"))?.newestMatching)
    }

    @Test
    fun `never matches a yanked version of anyhow`() {
        assertEquals(
            VersionHint(
                "1.0.105",
                null,
                "Newer version 1.0.105 available (no version matches \"=1.0.46\")",
                "Update to 1.0.105",
                "=1.0.105",
            ),
            hint("=1.0.46", fixture("anyhow")),
        )
        assertNull(hint("1.0.46", fixture("anyhow")))
    }

    @Test
    fun `leaves the pre-releases of rand out unless the requirement names one`() {
        val rand = fixture("rand")
        assertEquals("0.10.5", hint("0.9", rand)?.newest)
        assertEquals("0.9.5", hint("0.9", rand)?.newestMatching)
        assertNull(hint("0.10", rand))
        val named = hint("=0.10.0-rc.7", rand)
        assertEquals("0.10.5", named?.newest)
        assertEquals("0.10.0-rc.7", named?.newestMatching)
        assertEquals("Update to 0.10.5", named?.fixTitle)
        assertEquals("=0.10.5", named?.replacement)
    }

    @Test
    fun `counts a pre-release as newest when the requirement names one`() {
        val versions = list("1.0.0", "2.0.0-rc.1")
        assertEquals("2.0.0-rc.1", hint("1.0.0-beta.1", versions)?.newest)
        assertEquals("1.0.0", hint("1.0.0-beta.1", versions)?.newestMatching)
        assertNull(hint("1.0", versions))
    }

    @Test
    fun `gives no hint without a candidate`() {
        assertNull(hint("1.0", emptyList()))
        assertNull(hint("1.0", list("1.0.0!", "2.0.0!")))
        assertNull(hint("1.0", list("2.0.0-rc.1")))
        assertNull(hint("1.0", list("not a version", "1.2")))
    }

    @Test
    fun `gives no hint for a requirement that does not parse`() {
        assertNull(hint("garbage", list("2.0.0")))
        assertNull(hint("", list("2.0.0")))
    }

    @Test
    fun `ignores a yanked newer version`() {
        assertNull(hint("1.0", list("1.0.0", "1.1.0", "2.0.0!")))
    }

    @Test
    fun `finds the newest by semver and not by list order`() {
        val hint = hint("1.0", list("2.0.0", "10.0.0", "1.5.0", "9.0.0"))
        assertEquals("10.0.0", hint?.newest)
        assertEquals("1.5.0", hint?.newestMatching)
    }

    @Test
    fun `words the message with the matching version`() {
        assertEquals(
            "Newer version 2.1.0 available (1.0.215 is the newest that matches \"1.0\")",
            hint("1.0", list("1.0.2", "1.0.215", "2.1.0"))?.message,
        )
    }

    @Test
    fun `words the message without a matching version`() {
        assertEquals(
            "Newer version 0.5.0 available (no version matches \"=0.1.0\")",
            hint("=0.1.0", list("0.5.0"))?.message,
        )
    }

    @Test
    fun `offers no fix when the requirement cannot keep its form`() {
        val hint = hint(">=1.0, <2", list("1.5.0", "3.0.0"))
        assertNotNull(hint)
        assertEquals("3.0.0", hint?.newest)
        assertEquals("1.5.0", hint?.newestMatching)
        assertNull(hint?.fixTitle)
        assertNull(hint?.replacement)
    }

    @ParameterizedTest(name = "{0} for {1} is {2}")
    @CsvSource(
        "1.0, 2.1.0, 2.1",
        "1, 2.1.0, 2",
        "1.0.5, 2.1.0, 2.1.0",
        "^1.2, 2.1.0, ^2.1",
        "~0.3.1, 2.1.0, ~2.1.0",
        "=1.0.5, 2.1.0, =2.1.0",
        "1.*, 2.1.0, 2.*",
        "1.2.*, 2.1.0, 2.1.*",
        "1.x, 2.1.0, 2.x",
        "^1.*, 2.1.0, ^2.*",
        "~1.2.*, 2.1.0, ~2.1.*",
        "=1.*, 2.1.0, =2.*",
        "1.*.*, 2.1.0, 2.*",
        "^1.0.*, 2.1.0, ^2.1.*",
        "' 1.0 ', 2.1.0, 2.1",
        "^ 1.2, 2.1.0, ^2.1",
        "~1, 2.1.0, ~2",
        "1.0.0-beta.1, 2.1.0, 2.1.0",
        "1.0, 2.0.0-rc.1, 2.0.0-rc.1",
        "^1.2, 2.0.0-rc.1, ^2.0.0-rc.1",
        "=1.0, 2.0.0-rc.1+b5, =2.0.0-rc.1",
        "1.0, 2.1.0+build, 2.1",
        "1.2, 2.1.0, 2.1",
        "0.3, 0.4.12, 0.4",
        "0.3.1, 0.4.12, 0.4.12",
    )
    fun `updates a requirement and keeps its form`(
        requirement: String,
        version: String,
        expected: String,
    ) {
        assertEquals(expected, VersionHints.updatedRequirement(requirement, version))
    }

    @ParameterizedTest(name = "{0} for {1} has no update")
    @CsvSource(
        "'>=1.0', 2.1.0",
        "'>1.0', 2.1.0",
        "'<2', 2.1.0",
        "'<=2', 2.1.0",
        "'*', 2.1.0",
        "'1.0, <3', 2.1.0",
        "'>=1.0, <3', 2.1.0",
        "'', 2.1.0",
        "garbage, 2.1.0",
        "1.0, garbage",
        "1.0, 2.1",
        "'1.*', 2.0.0-rc.1",
    )
    fun `gives no update when the requirement cannot keep its form`(
        requirement: String,
        version: String,
    ) {
        assertNull(VersionHints.updatedRequirement(requirement, version))
    }
}
