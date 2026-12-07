package dev.sluide.editors.markdown

import dev.sluide.editors.markdown.editing.TextChange
import javafx.scene.control.IndexRange
import org.junit.jupiter.params.provider.Arguments
import kotlin.test.assertEquals

/**
 * A text with a selection, the one notation of the pure-function tests: `⟨` and `⟩` around the selection or `‸` for a
 * caret.
 */
internal data class Marked(
    val text: String,
    val selection: IndexRange,
)

internal fun parseMarked(marked: String): Marked {
    val caret = marked.indexOf('‸')
    if (caret >= 0) {
        return Marked(marked.replace("‸", ""), IndexRange(caret, caret))
    }
    val open = marked.indexOf('⟨')
    val close = marked.indexOf('⟩')
    require(open in 0 until close) { "No selection marks in: $marked" }
    return Marked(marked.replace("⟨", "").replace("⟩", ""), IndexRange(open, close - 1))
}

internal fun render(
    text: String,
    selection: IndexRange,
): String =
    if (selection.start == selection.end) {
        text.substring(0, selection.start) + "‸" + text.substring(selection.start)
    } else {
        text.substring(0, selection.start) + "⟨" +
            text.substring(selection.start, selection.end) + "⟩" + text.substring(selection.end)
    }

/** Applies [change] to [text] and renders the result with its selection marked. */
internal fun applied(
    text: String,
    change: TextChange,
): String {
    val edits = change.edits.sortedBy { it.start }
    edits.zipWithNext { a, b -> require(a.end <= b.start) { "Overlapping edits: $a, $b" } }
    val result = StringBuilder(text)
    edits.asReversed().forEach { result.replace(it.start, it.end, it.text) }
    return render(result.toString(), change.selection)
}

internal fun checkChange(
    input: String,
    expected: String,
    action: (String, IndexRange) -> TextChange,
) {
    val (text, selection) = parseMarked(input)
    assertEquals(expected, applied(text, action(text, selection)), "for: $input")
}

internal fun case(
    input: String,
    expected: String,
): Arguments = Arguments.of(input, expected)

internal const val CARET = '‸'

/** [parseMarked] as a pair, for texts that may have no mark at all: the caret is then at 0. */
internal fun unmark(marked: String): Pair<String, IndexRange> =
    if (CARET !in marked &&
        '⟨' !in marked
    ) {
        marked to IndexRange(0, 0)
    } else {
        parseMarked(marked).let { it.text to it.selection }
    }

/** The text after [this] change with the new selection marked; null when there is no change result. */
internal fun TextChange?.appliedTo(text: String): String? = if (this == null) null else applied(text, this)
