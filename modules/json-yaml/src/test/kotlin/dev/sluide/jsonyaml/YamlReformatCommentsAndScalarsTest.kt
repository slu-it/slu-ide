package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** Comments and scalars of every kind. */
internal class YamlReformatCommentsAndScalarsTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("comments")
    fun `lays out comments`(row: YamlRow) {
        assertEquals(row.expected, row.reformatted())
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("blockScalars")
    fun `shifts block scalars with their owner`(row: YamlRow) {
        assertEquals(row.expected, row.reformatted())
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("multiLine")
    fun `shifts multi-line plain and quoted scalars`(row: YamlRow) {
        assertEquals(row.expected, row.reformatted())
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("flow")
    fun `spaces flow collections`(row: YamlRow) {
        assertEquals(row.expected, row.reformatted())
    }

    companion object {
        @JvmStatic
        fun flow() = YamlReformatTables.flow

        @JvmStatic
        fun comments() = YamlReformatTables.comments

        @JvmStatic
        fun blockScalars() = YamlReformatTables.blockScalars

        @JvmStatic
        fun multiLine() = YamlReformatTables.multiLine
    }
}
