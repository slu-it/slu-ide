package dev.sluide.cargo.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class CargoRequirementsTest {
    @ParameterizedTest(name = "{0} matches {1}: {2}")
    @CsvSource(
        // Caret, bare and explicit
        "1.2.3, 1.2.3, true",
        "1.2.3, 1.9.0, true",
        "1.2.3, 1.2.2, false",
        "1.2.3, 2.0.0, false",
        "^1.2.3, 1.99.99, true",
        "^1.2.3, 2.0.0, false",
        "^0.2.3, 0.2.9, true",
        "^0.2.3, 0.3.0, false",
        "^0.2.3, 0.2.2, false",
        "^0.0.3, 0.0.3, true",
        "^0.0.3, 0.0.4, false",
        "^1.2, 1.2.0, true",
        "^1.2, 1.9.9, true",
        "^1.2, 1.1.9, false",
        "^1.2, 2.0.0, false",
        "^0, 0.9.9, true",
        "^0, 1.0.0, false",
        "^0.0, 0.0.9, true",
        "^0.0, 0.1.0, false",
        "0.2, 0.2.5, true",
        "0.2, 0.3.0, false",
        "1, 1.4.0, true",
        "1, 2.0.0, false",
        "1.0, 1.0.215, true",
        "1.0, 2.1.0, false",
        // Tilde
        "~1.2.3, 1.2.3, true",
        "~1.2.3, 1.2.9, true",
        "~1.2.3, 1.3.0, false",
        "~1.2.3, 1.2.2, false",
        "~1.2, 1.2.7, true",
        "~1.2, 1.3.0, false",
        "~1, 1.9.0, true",
        "~1, 2.0.0, false",
        "~0, 0.9.0, true",
        "~0, 1.0.0, false",
        // Exact
        "=1.2.3, 1.2.3, true",
        "=1.2.3, 1.2.4, false",
        "=1.2, 1.2.9, true",
        "=1.2, 1.3.0, false",
        "=1, 1.9.9, true",
        "=1, 2.0.0, false",
        // Wildcards
        "*, 0.0.1, true",
        "*, 99.1.1, true",
        "1.*, 1.0.0, true",
        "1.*, 1.9.9, true",
        "1.*, 2.0.0, false",
        "1.*, 0.9.9, false",
        "1.2.*, 1.2.0, true",
        "1.2.*, 1.2.9, true",
        "1.2.*, 1.3.0, false",
        "1.2.*, 1.1.9, false",
        // A wildcard after an operator, and two wildcards (dtolnay/semver)
        "^1.*, 1.9.0, true",
        "^1.*, 2.0.0, false",
        "~1.*, 1.9.0, true",
        "~1.*, 2.0.0, false",
        "=1.*, 1.9.0, true",
        "=1.*, 2.0.0, false",
        "=1.2.*, 1.2.9, true",
        "=1.2.*, 1.3.0, false",
        ">=1.2.*, 1.2.0, true",
        ">=1.2.*, 1.1.9, false",
        ">1.*, 1.9.9, false",
        ">1.*, 2.0.0, true",
        "<1.2.*, 1.1.9, true",
        "<1.2.*, 1.2.0, false",
        "<=1.2.*, 1.2.9, true",
        "<=1.2.*, 1.3.0, false",
        "1.*.*, 1.9.9, true",
        "1.*.*, 2.0.0, false",
        "x, 5.0.0, true",
        "1.x, 1.5.0, true",
        "1.X.x, 1.5.0, true",
        // Comparisons
        ">1.2.3, 1.2.4, true",
        ">1.2.3, 1.2.3, false",
        ">1.2, 1.2.9, false",
        ">1.2, 1.3.0, true",
        ">1, 1.9.9, false",
        ">1, 2.0.0, true",
        ">=1.2.3, 1.2.3, true",
        ">=1.2.3, 1.2.2, false",
        ">=1.2, 1.2.0, true",
        ">=1.2, 1.1.9, false",
        ">=1, 1.0.0, true",
        ">=1, 0.9.9, false",
        "<1.2.3, 1.2.2, true",
        "<1.2.3, 1.2.3, false",
        "<1.2, 1.1.9, true",
        "<1.2, 1.2.0, false",
        "<1, 0.9.9, true",
        "<1, 1.0.0, false",
        "<=1.2.3, 1.2.3, true",
        "<=1.2.3, 1.2.4, false",
        "<=1.2, 1.2.9, true",
        "<=1.2, 1.3.0, false",
        "<=1, 1.9.9, true",
        "<=1, 2.0.0, false",
        // Comma lists
        "'>=1.2, <1.5', 1.4.9, true",
        "'>=1.2, <1.5', 1.5.0, false",
        "'>=1.2, <1.5', 1.1.9, false",
        "'>= 1.2 , < 1.5', 1.3.0, true",
        "^ 1.2, 1.3.0, true",
        // Build metadata is ignored
        "1.0.0, 1.0.0+build.5, true",
        "1.0.0+meta, 1.0.0, true",
    )
    fun `matches a version by Cargo's rules`(
        requirement: String,
        version: String,
        expected: Boolean,
    ) {
        assertEquals(expected, CargoRequirements.matches(requirement, version))
    }

    @ParameterizedTest(name = "{0} matches {1}: {2}")
    @CsvSource(
        // A pre-release matches only through a comparator naming the same major.minor.patch with a pre-release
        "1.0, 1.0.1-beta, false",
        "^1.0.0-beta.1, 1.0.0-beta.2, true",
        "^1.0.0-beta.1, 1.0.0-beta.1, true",
        "^1.0.0-beta.2, 1.0.0-beta.1, false",
        "^1.0.0-beta.1, 1.0.0, true",
        "^1.0.0-beta.1, 1.0.1-beta.1, false",
        "^1.0.0-beta.1, 1.2.0, true",
        ">=1.0.0-rc.1, 1.0.0-rc.2, true",
        ">=1.0.0-rc.1, 1.0.0-alpha, false",
        ">=1.0.0-rc.1, 1.1.0-rc.1, false",
        "*, 1.0.0-rc.1, false",
        "1.*, 1.0.0-rc.1, false",
        "<2.0.0, 2.0.0-rc.1, false",
        "<2.0.0-rc.2, 2.0.0-rc.1, true",
        "'>=1.0.0-alpha.1, <1.0.0', 1.0.0-alpha.5, true",
        "'>=1.0.0-alpha.1, <1.0.0', 1.0.0, false",
        // Pre-release order: numeric before alphanumeric, shorter before longer
        "=1.0.0-alpha, 1.0.0-alpha, true",
        ">1.0.0-alpha, 1.0.0-alpha.1, true",
        ">1.0.0-alpha.1, 1.0.0-alpha.beta, true",
        ">1.0.0-alpha.beta, 1.0.0-beta, true",
        ">1.0.0-beta.2, 1.0.0-beta.11, true",
        ">1.0.0-beta.11, 1.0.0-rc.1, true",
        "<1.0.0-rc.1, 1.0.0-beta.11, true",
        "<=1.2.3-rc.1, 1.2.3-rc.2, false",
        "<=1.2.3-rc.2, 1.2.3-rc.1, true",
        ">1.2.3-rc.1, 1.2.3-rc.1, false",
        ">1.2.3-rc.1, 1.2.3-rc.2, true",
        "=1.2.3-rc.1, 1.2.3-rc.1, true",
        "=1.2.3-rc.1, 1.2.3-rc.2, false",
        "~1.2.3-rc.1, 1.2.3-rc.2, true",
        "~1.2.3-rc.1, 1.2.4, true",
        "~1.2.3-rc.1, 1.3.0, false",
        "^0.0.3-rc.1, 0.0.3-rc.2, true",
        "^0.0.3-rc.1, 0.0.3, true",
        "^0.0.3-rc.1, 0.0.4, false",
        "^0.2.3-rc.1, 0.2.9, true",
        "^0.2.3-rc.1, 0.3.0, false",
    )
    fun `matches pre-releases only through a comparator with a pre-release`(
        requirement: String,
        version: String,
        expected: Boolean,
    ) {
        assertEquals(expected, CargoRequirements.matches(requirement, version))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", " ", ",", "1.2.3.4", "a", "1.a", "^", ">=", "1,", ",1", "1..2", "1.*.3", "*.1", "=*", "1.2.3-", "v1.2",
            "~", "1.0.0-beta.*", "1.-1", "1.2.99999999999999999999", "!1.0", ">>1", "1.0 2.0",
            "1.2-beta", "1-beta", "1.2.*-beta",
            "01.2", "1.02", "1.2.03", "00", "1.0.0-01", "^*", "~*", ">=*", "1.2.*.*",
            "1.*.*.*", "*, <2", ">=1, *", "x, 1",
        ],
    )
    fun `rejects what is no requirement`(requirement: String) {
        assertFalse(CargoRequirements.isValid(requirement), requirement)
        assertFalse(CargoRequirements.matches(requirement, "1.0.0"), requirement)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "1", "1.2", "^1.2.3", "~0.3", "=1.2.3", "*", "1.*", "1.2.*", ">=1, <2", "^1.0.0-beta.1", " 1.0 ",
            "0", "^1.*", "1.*.*", "x",
        ],
    )
    fun `accepts the forms of Cargo`(requirement: String) {
        assertTrue(CargoRequirements.isValid(requirement), requirement)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "1", "1.2", "x", "1.2.3.4", "1.a.3", "-1.0.0", "1.0.0-", "1.0.0-a..b",
            "99999999999999999999.0.0",
        ],
    )
    fun `a version that is no version matches nothing`(version: String) {
        assertFalse(CargoRequirements.matches("*", version), version)
    }

    @ParameterizedTest(name = "{0} names a pre-release: {1}")
    @CsvSource(
        "^1.0.0-beta.1, true",
        "'>=1.0.0, <2.0.0-rc.1', true",
        "1.0.0, false",
        "1.*, false",
        "*, false",
        "garbage, false",
    )
    fun `says whether a requirement names a pre-release`(
        requirement: String,
        expected: Boolean,
    ) {
        assertEquals(expected, CargoRequirements.namesPreRelease(requirement))
    }
}
