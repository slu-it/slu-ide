package dev.sluide.editors.intelligence.format

import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatResult
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

/** The labels of the format actions, and the result shrunk to the part that differs. */
class FormatLabelsTest {
    @ParameterizedTest
    @CsvSource(
        "REFORMAT, false, Reformat File",
        "REFORMAT, true, Reformat Selection",
        "MINIFY, false, Minify File",
        "MINIFY, true, Minify Selection",
        "SORT_KEYS, false, Sort Keys",
        "SORT_KEYS, true, Sort Keys in Selection",
    )
    fun `an action's label names the file or the selection`(
        action: FormatAction,
        hasSelection: Boolean,
        label: String,
    ) {
        assertEquals(label, formatLabel(action, hasSelection))
    }

    @Test
    fun `a result covering the whole text where one line differs shrinks to that part, the caret kept`() {
        val snapshot = "{\n  \"a\": 1,\n  \"b\":2\n}\n"
        val formatted = "{\n  \"a\": 1,\n  \"b\": 2\n}\n"

        val shrunk = shrink(snapshot, FormatResult.Changed(0, snapshot.length, formatted, 17))

        assertEquals(FormatResult.Changed(18, 18, " ", 17), shrunk)
    }

    @Test
    fun `a result inside the text is shrunk at absolute offsets`() {
        val snapshot = "x = [1,2]\ny = [3,4]\n"

        val shrunk = shrink(snapshot, FormatResult.Changed(14, 19, "[3, 4]", 5))

        assertEquals(FormatResult.Changed(17, 17, " ", 5), shrunk)
    }
}
