package dev.sluide.editors.intelligence.keypath

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

/** Which crumbs the status item shows of a path: all up to eight, else the first, `…` and the last six. */
class KeyPathCrumbsTest {
    @ParameterizedTest(name = "{0} crumbs show as {1}")
    @CsvSource(
        "0, ''",
        "1, 0",
        "8, 0 1 2 3 4 5 6 7",
        "9, 0 … 3 4 5 6 7 8",
        "10, 0 … 4 5 6 7 8 9",
    )
    fun `up to eight crumbs show all, more show the first, an ellipsis and the last six`(
        count: Int,
        expected: String,
    ) {
        val shown = shownCrumbs((0 until count).toList())

        assertEquals(expected, shown.joinToString(" ") { it?.toString() ?: "…" })
    }
}
