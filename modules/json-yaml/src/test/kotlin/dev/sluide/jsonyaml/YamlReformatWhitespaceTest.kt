package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** Whitespace outside scalars, line breaks, byte order mark and documents. */
internal class YamlReformatWhitespaceTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    fun `reformats`(row: YamlRow) {
        assertEquals(row.expected, row.reformatted())
    }

    companion object {
        @JvmStatic
        fun rows() = YamlReformatTables.whitespace
    }
}
