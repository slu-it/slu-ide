package dev.sluide.rustcommon

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.assertEquals

class RustSourcesTest {
    @ParameterizedTest
    @CsvSource(
        "/work/demo/src/lib.rs, true",
        "/work/demo/src/LIB.RS, true",
        "/work/demo/src/main.Rs, true",
        "/work/demo/src/lib.rs.bak, false",
        "/work/demo/Cargo.toml, false",
        "/work/demo/rs, false",
        "/, false",
    )
    fun `a Rust source is a file whose name ends in rs, in any case`(
        file: String,
        rust: Boolean,
    ) {
        assertEquals(rust, isRustSource(Path.of(file)))
    }
}
