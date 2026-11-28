package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** The text after a reformat outcome is applied; the text itself when nothing changes. */
internal fun YamlRow.reformatted(): String =
    when (val outcome = YamlFormat.reformat(input, FormatIndent(false, size), null, 0)) {
        is FormatOutcome.Changed -> input.replaceRange(outcome.start, outcome.end, outcome.text)
        FormatOutcome.Unchanged -> input
        else -> "outcome: $outcome"
    }

/** Block layout: indentation, dashes, gaps. */
internal class YamlReformatTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    fun `reformats`(row: YamlRow) {
        assertEquals(row.expected, row.reformatted())
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("explicitKeys")
    fun `keeps explicit key entries as written`(row: YamlRow) {
        assertEquals(row.expected, row.reformatted())
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("kubernetes")
    fun `reformats real-world files`(row: YamlRow) {
        assertEquals(row.expected, row.reformatted())
    }

    companion object {
        @JvmStatic
        fun kubernetes() = YamlReformatTables.kubernetes

        @JvmStatic
        fun explicitKeys() = YamlReformatTables.explicitKeys

        @JvmStatic
        fun rows() = YamlReformatTables.layout
    }
}
