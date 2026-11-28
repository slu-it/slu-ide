package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** Every expected text of the reformat tables must itself mean what its input means, and be a fixed point. */
internal class YamlReformatTablesTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    fun `the expected text has the input's data and comments`(row: YamlRow) {
        val input = YamlFingerprint.of(row.input, { false })
        assertNotNull(input, "the input parses")
        assertEquals(input, YamlFingerprint.of(row.expected, { false }))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    fun `the expected text is already formatted`(row: YamlRow) {
        assertEquals(FormatOutcome.Unchanged, YamlFormat.reformat(row.expected, FormatIndent(false, row.size), null, 0))
    }

    companion object {
        @JvmStatic
        fun rows(): List<YamlRow> =
            with(YamlReformatTables) {
                layout + kubernetes + whitespace + comments + blockScalars + multiLine + flow +
                    explicitKeys
            }
    }
}
