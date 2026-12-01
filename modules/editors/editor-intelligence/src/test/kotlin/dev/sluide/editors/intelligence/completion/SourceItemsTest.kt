package dev.sluide.editors.intelligence.completion

import dev.sluide.editors.intelligence.SourceCompletion
import dev.sluide.editors.intelligence.SourceCompletions
import org.eclipse.lsp4j.MarkupContent
import org.eclipse.lsp4j.MarkupKind
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * How [sourceItems] lets a source's items be filtered by the word at the caret when the source anchors them before it
 * (ADR 0145, amendment 2026-11-28): the label without the fixed part between the anchor and the word.
 */
internal class SourceItemsTest {
    @ParameterizedTest(name = "{0} anchored at {1}, {2}: {3}")
    @CsvSource(
        "'x = {{\$uu', '$', '\$uuid', uuid",
        "'Content-T', 'C', 'Content-Type', Type",
        "'content-t', 'c', 'Content-Type', Type",
        "'Content-Type: application/j', 'a', 'application/json', json",
        "'x = {{\$random.in', '$', '\$random.integer', integer",
    )
    fun `an item anchored before the word at the caret filters by its label without the part before the word`(
        text: String,
        anchorAt: String,
        label: String,
        filterText: String,
    ) {
        assertEquals(filterText, filterTextOf(text, anchorAt, label))
    }

    @ParameterizedTest(name = "{0} anchored at {1}")
    @CsvSource(
        "'x = util.Li', 'L', 'List'",
        "'x = abcd', 'c', 'cde'",
    )
    fun `an item anchored at the word's start or within it filters by its label`(
        text: String,
        anchorAt: String,
        label: String,
    ) {
        assertEquals(null, filterTextOf(text, anchorAt, label))
    }

    @Test
    fun `an item whose label does not start with the part before the word filters by its label`() {
        assertEquals(null, filterTextOf("x = {{\$uu", "$", "uuid"))
    }

    @Test
    fun `an item anchored on an earlier line drops the part before the word from the caret's line start`() {
        assertEquals("Type", filterTextOf("Accept: */*\nContent-T", "A", "Content-Type"))
    }

    @Test
    fun `an item's documentation is Markdown for the pane beside the list`() {
        val item = sourceItems(SourceCompletions(0, listOf(SourceCompletion("a", documentation = "**b**"))), "a", 1)

        assertEquals(Either.forRight(MarkupContent(MarkupKind.MARKDOWN, "**b**")), item.single().documentation)
    }

    @Test
    fun `an item replacing past the caret ends its edit there and keeps that end, within the text, for later typing`() {
        // {"na|"} with the caret after "na": the item replaces the auto-closed quote too.
        val text = "{\"na\"}"
        val items =
            sourceItems(
                SourceCompletions(
                    1,
                    listOf(SourceCompletion("\"name\"", replaceEnd = 5), SourceCompletion("x", replaceEnd = 99)),
                ),
                text,
                4,
            )

        assertEquals(Range(Position(0, 1), Position(0, 5)), items[0].textEdit.left.range)
        assertEquals(ReplaceEnd(5), items[0].data)
        assertEquals(ReplaceEnd(text.length), items[1].data, "clamped to the text")
        assertNull(sourceItems(SourceCompletions(1, listOf(SourceCompletion("y"))), text, 4).single().data)
    }

    @Test
    fun `a replace end before the caret counts as the caret`() {
        val item =
            sourceItems(
                SourceCompletions(1, listOf(SourceCompletion("x", replaceEnd = 2))),
                "{\"na\"}",
                4,
            ).single()

        assertEquals(Position(0, 4), item.textEdit.left.range.end)
        assertEquals(ReplaceEnd(4), item.data)
    }

    private fun filterTextOf(
        text: String,
        anchorAt: String,
        label: String,
    ) = sourceItems(SourceCompletions(text.indexOf(anchorAt), listOf(SourceCompletion(label))), text, text.length)
        .single()
        .filterText
}
