package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.markdown.editing.TextChange
import dev.sluide.editors.markdown.tables.appliedTo
import dev.sluide.editors.markdown.tables.unmark
import javafx.scene.control.IndexRange
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** [MarkdownTableKeys]: which table function each key runs, and where it counts the caret. */
class MarkdownTableKeysTest {
    private fun key(name: String): (String, IndexRange) -> TextChange? =
        when (name) {
            "Tab" -> MarkdownTableKeys::tab
            "Shift+Tab" -> MarkdownTableKeys::shiftTab
            else -> MarkdownTableKeys::enter
        }

    /** [marked] after [keyName], marked again; null when the key leaves it to the next handler. */
    private fun press(
        keyName: String,
        marked: String,
    ): String? {
        val (text, selection) = unmark(marked)
        return key(keyName)(text, selection).appliedTo(text)
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("keys")
    fun `each key runs its table function at the caret, also with a selection in one table`(
        keyName: String,
        marked: String,
        expected: String,
    ) {
        assertEquals(expected, press(keyName, marked))
    }

    @ParameterizedTest
    @ValueSource(strings = ["Tab", "Shift+Tab", "Enter"])
    fun `outside a table, and with a selection that reaches out of one, each key is left to the next handler`(
        keyName: String,
    ) {
        assertNull(press(keyName, "text‸\n\n$TABLE"), "outside")
        assertNull(press(keyName, "te«xt\n\n| a»   | b   |\n| --- | --- |\n| 1   | 2   |"), "from text into a table")
        assertNull(
            press(keyName, "$TABLE\n\n| «c   | d   |\n| --- | --- |\n| 3   | 4   |\n\nte»xt"),
            "from a table into the text",
        )
        assertNull(
            press(keyName, "| «a   | b   |\n| --- | --- |\n| 1   | 2   |\n\n| c»   | d   |\n| --- | --- |"),
            "over two tables",
        )
    }

    @Test
    fun `Enter at the very start of a table's header line is left to the editor, which pushes the table down`() {
        assertNull(press("Enter", "‸$TABLE"))
        assertNull(press("Enter", "text\n\n‸$TABLE"))
        assertEquals(
            "| a   | b   |\n| --- | --- |\n| ‸    |     |\n| 1   | 2   |",
            press("Enter", "|‸ a   | b   |\n| --- | --- |\n| 1   | 2   |"),
            "one character further it adds a row",
        )
        assertEquals("| a   | «b»   |\n| --- | --- |\n| 1   | 2   |", press("Tab", "‸$TABLE"), "Tab still moves")
    }

    @Test
    fun `the caret is the selection's end`() {
        // From cell a to cell b: Tab goes on from b, where a selection made by Tab itself has its caret.
        assertEquals(
            "| a   | b   |\n| --- | --- |\n| «1»   | 2   |",
            press("Tab", "| «a   | b»   |\n| --- | --- |\n| 1   | 2   |"),
        )
    }

    companion object {
        private const val TABLE = "| a   | b   |\n| --- | --- |\n| 1   | 2   |"

        @JvmStatic
        fun keys(): Stream<Arguments> =
            Stream.of(
                Arguments.of("Tab", "| a‸ | b |\n|-|-|\n| 1 | 2 |", "| a   | «b»   |\n| --- | --- |\n| 1   | 2   |"),
                Arguments.of("Tab", "| a | b |\n|-|-|\n| «1» | 2 |", "| a   | b   |\n| --- | --- |\n| 1   | «2»   |"),
                // In a table further down.
                Arguments.of(
                    "Tab",
                    "text\n\n| a | b |\n|-|-|\n| «1» | 2 |",
                    "text\n\n| a   | b   |\n| --- | --- |\n| 1   | «2»   |",
                ),
                // From the table's very start.
                Arguments.of("Tab", "«| a | b» |\n|-|-|\n| 1 | 2 |", "| a   | b   |\n| --- | --- |\n| «1»   | 2   |"),
                Arguments.of(
                    "Shift+Tab",
                    "| a | b‸ |\n|-|-|\n| 1 | 2 |",
                    "| «a»   | b   |\n| --- | --- |\n| 1   | 2   |",
                ),
                Arguments.of(
                    "Shift+Tab",
                    "| a | b |\n|-|-|\n| 1 | «2» |",
                    "| a   | b   |\n| --- | --- |\n| «1»   | 2   |",
                ),
                Arguments.of(
                    "Enter",
                    "| a | b |\n|-|-|\n| 1‸ | 2 |",
                    "| a   | b   |\n| --- | --- |\n| 1   | 2   |\n| ‸    |     |",
                ),
                Arguments.of(
                    "Enter",
                    "| a | b |\n|-|-|\n| «1» | 2 |",
                    "| a   | b   |\n| --- | --- |\n| 1   | 2   |\n| ‸    |     |",
                ),
            )
    }
}
