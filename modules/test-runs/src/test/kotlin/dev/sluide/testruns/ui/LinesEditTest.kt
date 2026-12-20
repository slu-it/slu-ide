package dev.sluide.testruns.ui

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

/** The edits applied to a text that holds lines as a text area does: joined by line breaks, none as an empty text. */
internal class LinesEditTest {
    private fun apply(
        lines: List<String>,
        edit: (lengthOf: (Int) -> Int) -> LinesEdit,
    ): String {
        val text = lines.joinToString("\n")
        val made = edit { lines[it].length }
        val offset = { line: Int, column: Int -> lines.take(line).sumOf { it.length + 1 } + column }
        return text.substring(0, offset(made.fromLine, made.fromColumn)) + made.text +
            text.substring(offset(made.toLine, made.toColumn))
    }

    private fun lines(text: String) = if (text.isEmpty()) emptyList() else text.split("|")

    @ParameterizedTest
    @CsvSource(
        "'', 0, x|y",
        "a|b, 2, x",
        "a|b, 2, x|y",
        "a|b, 0, x|y",
        "a|b, 1, x",
        "a|, 1, x",
        "'', 0, ''",
    )
    fun `inserting lines anywhere gives the lines joined`(
        before: String,
        index: Int,
        inserted: String,
    ) {
        val old = lines(before)
        val added = inserted.split("|")
        val text = apply(old) { lineInsertion(old.size, index, added, it) }
        assertEquals((old.take(index) + added + old.drop(index)).joinToString("\n"), text)
    }

    @ParameterizedTest
    @CsvSource(
        "a|b|c, 0, 3",
        "a|b|c, 2, 3",
        "a|b|c, 1, 3",
        "a|b|c, 0, 1",
        "a|b|c, 0, 2",
        "a|b|c, 1, 2",
        "a||c, 1, 2",
        "a, 0, 1",
    )
    fun `removing lines anywhere gives the rest joined`(
        before: String,
        from: Int,
        to: Int,
    ) {
        val old = lines(before)
        val text = apply(old) { lineRemoval(old.size, from, to, it) }
        assertEquals((old.take(from) + old.drop(to)).joinToString("\n"), text)
    }
}
