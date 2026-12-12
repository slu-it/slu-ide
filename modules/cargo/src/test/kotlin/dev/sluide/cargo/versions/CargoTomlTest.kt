package dev.sluide.cargo.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path

class CargoTomlTest {
    @ParameterizedTest(name = "{0} is a Cargo.toml: {1}")
    @CsvSource(
        "Cargo.toml, true",
        "/p/app/Cargo.toml, true",
        "cargo.toml, false",
        "Other.toml, false",
        "Cargo.toml.bak, false",
        "/, false",
    )
    fun `only a file named exactly Cargo toml counts`(
        path: String,
        expected: Boolean,
    ) {
        assertEquals(expected, isCargoToml(Path.of(path)))
    }
}
