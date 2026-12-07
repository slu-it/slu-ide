package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.markdown.tables.unmark
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

/** [placeInCell]: where the caret is in the text of its table cell. */
class CellPlaceTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("places")
    fun `the caret's place in its cell's text, clamped to it`(
        name: String,
        marked: String,
        expected: Int,
    ) {
        val (text, selection) = unmark(marked)
        assertEquals(expected, placeInCell(text, selection.end))
    }

    companion object {
        @JvmStatic
        fun places(): Stream<Arguments> =
            Stream.of(
                Arguments.of("in the text", "| ab‸c | d |\n|-|-|", 2),
                Arguments.of("in a table further down", "text\n\n| ab‸c | d |\n|-|-|", 2),
                Arguments.of("in the padding before the text", "| a |  ‸ bc |\n|-|-|", 0),
                Arguments.of("in the padding after the text", "| a | bc ‸ |\n|-|-|", 2),
                Arguments.of("right before the pipe after the text", "| ab‸| c |\n|-|-|", 2),
                Arguments.of("after the last pipe: the last cell", "| a | bc |‸\n|-|-|", 2),
                Arguments.of("at the table's start", "text\n\n‸| a | b |\n|-|-|", 0),
                Arguments.of("in a row without outer pipes", "a | b\n-|-\nlo‸ng | 2", 2),
                Arguments.of("in the delimiter row", "| abc | d |\n|--‸-|-|", 0),
                Arguments.of("between two tables", "| abc |\n|-|\n\nte‸xt\n\n| def |\n|-|", 0),
            )
    }
}
