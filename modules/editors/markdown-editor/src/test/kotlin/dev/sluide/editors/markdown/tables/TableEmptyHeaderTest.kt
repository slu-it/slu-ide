package dev.sluide.editors.markdown.tables

import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

/** `|` over `|-|` is a table with one empty header cell: the model has at least one column. */
internal class TableEmptyHeaderTest {
    private fun run(
        marked: String,
        action: (String, Int) -> TextChange?,
    ): String? {
        val (text, selection) = unmark(marked)
        return action(text, selection.end).appliedTo(text)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    fun `every action works on a table with an empty header`(
        name: String,
        marked: String,
        action: (String, Int) -> TextChange?,
        expected: String,
    ) {
        assertEquals(expected, run(marked, action))
    }

    @Test
    fun `the caret is in the only column`() {
        val text = "|\n|-|\n| x |"
        val location = tableAt(text, 0)
        assertEquals(listOf(-1, 0), listOf(location?.row, location?.column))
        assertEquals(1, location?.table?.header?.size)
    }

    @Test
    fun `reformatting gives the empty header a cell`() {
        assertEquals("|     |\n| --- |\n", reformatTables("|\n|-|\n", null))
        assertEquals("|     |\n| --- |\n| x   |", reformatTables("|\n|-|\n| x |", null))
    }

    companion object {
        private const val EMPTY = "‸|\n|-|"
        private const val WITH_ROW = "‸|\n|-|\n| x |"

        @JvmStatic
        fun cases(): Stream<Arguments> {
            val next: (String, Int) -> TextChange? = ::nextCell
            val previous: (String, Int) -> TextChange? = ::previousCell
            val enter: (String, Int) -> TextChange? = ::addRowBelow
            val format: (String, Int) -> TextChange? = { t, c -> formatTable(t, c) }
            val right: (String, Int) -> TextChange? = { t, c -> insertColumn(t, c, false) }
            val left: (String, Int) -> TextChange? = { t, c -> insertColumn(t, c, true) }
            return Stream.of(
                Arguments.of("Tab appends a row", EMPTY, next, "|     |\n| --- |\n| ‸    |"),
                Arguments.of("Tab into the first row", WITH_ROW, next, "|     |\n| --- |\n| ⟨x⟩   |"),
                Arguments.of("Shift+Tab stays", EMPTY, previous, "| ‸    |\n| --- |"),
                Arguments.of("Enter", EMPTY, enter, "|     |\n| --- |\n| ‸    |"),
                Arguments.of("Enter with a row", WITH_ROW, enter, "|     |\n| --- |\n| ‸    |\n| x   |"),
                Arguments.of("format", WITH_ROW, format, "| ‸    |\n| --- |\n| x   |"),
                Arguments.of("column right", EMPTY, right, "|     | ‸    |\n| --- | --- |"),
                Arguments.of("column left", WITH_ROW, left, "| ‸    |     |\n| --- | --- |\n|     | x   |"),
            )
        }
    }
}
