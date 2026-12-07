package dev.sluide.editors.markdown.tables

import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TableReformatTest {
    private val two = "|a|b|\n|-|-|\n|1|2|\n\ntext\n\n|c|d|\n|-|-|\n|3|4|"
    private val first = "| a   | b   |\n| --- | --- |\n| 1   | 2   |"
    private val second = "| c   | d   |\n| --- | --- |\n| 3   | 4   |"

    @Test
    fun `without a range every table is formatted and the rest stays`() {
        assertEquals("$first\n\ntext\n\n$second", reformatTables(two, null))
    }

    @Test
    fun `a range formats only the tables it overlaps`() {
        assertEquals("$first\n\ntext\n\n|c|d|\n|-|-|\n|3|4|", reformatTables(two, IndexRange(0, 1)))
        assertEquals("|a|b|\n|-|-|\n|1|2|\n\ntext\n\n$second", reformatTables(two, IndexRange(two.length, two.length)))
        assertEquals("$first\n\ntext\n\n$second", reformatTables(two, IndexRange(2, two.length)))
    }

    @Test
    fun `a range touching no table changes nothing`() {
        assertNull(reformatTables(two, IndexRange(two.indexOf("text"), two.indexOf("text") + 4)))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unchanged")
    fun `returns null when nothing changes`(
        name: String,
        text: String,
    ) {
        assertNull(reformatTables(text, null))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changed")
    fun `formats with the prefix of the table`(
        name: String,
        text: String,
        expected: String,
    ) {
        assertEquals(expected, reformatTables(text, null))
    }

    @Test
    fun `hostile lines are no tables`() {
        assertNull(reformatTables("|".repeat(10_000), null))
        assertNull(reformatTables("`|".repeat(5_000) + "\n|-|", null))
        assertNull(reformatTables("|---|---|\n| 1 | 2 |", null))
    }

    @Test
    fun `reformatTables grows linearly with the text`() {
        assertGrowsLinearly({ n -> "| a | b |\n| - | - |\n" + "|1|2|\n".repeat(n) }) { text ->
            assertNotNull(reformatTables(text, null))
        }
        assertGrowsLinearly({ n -> "| a |\n| - |\n" + "| x ".repeat(n) + "|" }) { text ->
            assertNotNull(reformatTables(text, null))
        }
    }

    companion object {
        @JvmStatic
        fun unchanged(): Stream<Arguments> =
            Stream.of(
                Arguments.of("formatted", "| a   | b   |\n| --- | --- |\n| 1   | 2   |"),
                Arguments.of("no table", "text\n\nmore"),
                Arguments.of("empty", ""),
                Arguments.of("fenced table", "```\n|a|b|\n|-|-|\n```"),
                Arguments.of("front matter", "---\na | b\n|-|-|\n---\n"),
            )

        @JvmStatic
        fun changed(): Stream<Arguments> =
            Stream.of(
                Arguments.of("quote", "> |a|b|\n> |-|-|", "> | a   | b   |\n> | --- | --- |"),
                Arguments.of("list item", "- |a|\n  |-|\n  |1|", "- | a   |\n  | --- |\n  | 1   |"),
                Arguments.of(
                    "every line keeps its prefix",
                    "  |a|\n |-|\n    |1|",
                    "  | a   |\n | --- |\n    | 1   |",
                ),
                Arguments.of(
                    "after front matter and a fence",
                    "---\nk: v\n---\n\n```\n|x|\n```\n\n|a|\n|-|",
                    "---\nk: v\n---\n\n```\n|x|\n```\n\n| a   |\n| --- |",
                ),
                Arguments.of("trailing text kept", "|a|\n|-|\n\nafter", "| a   |\n| --- |\n\nafter"),
            )
    }
}
