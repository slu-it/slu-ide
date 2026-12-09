package dev.sluide.editors.markupediting

import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange

/** What a markup format's editing actions need of an editor, so that the actions run without a scene in tests. */
interface EditingTarget {
    /** The whole text, `\n` line breaks. */
    val text: String

    /** The selection; empty at the caret when nothing is selected. */
    val selection: IndexRange

    /** Whether the editor can be edited now (not read-only, not locked). */
    val editable: Boolean

    val indentStyle: IndentStyle

    /** Applies [change] as one undo step and selects its selection; false when the editor refused. */
    fun apply(change: TextChange): Boolean
}
