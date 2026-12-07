package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.OffsetEdit
import javafx.scene.control.IndexRange

/**
 * An editing action's result (ADR 0206): the [edits] to apply as one undo step, with offsets in the whole document as
 * the editor holds it (`\n` line breaks), and the [selection] to set afterwards, in the text after the edits (start is
 * the anchor, end the caret).
 */
internal data class TextChange(
    val edits: List<OffsetEdit>,
    val selection: IndexRange,
)
