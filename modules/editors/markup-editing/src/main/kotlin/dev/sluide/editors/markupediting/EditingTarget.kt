package dev.sluide.editors.markupediting

import dev.sluide.editors.core.ExtensibleCodeEditor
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

/** An [ExtensibleCodeEditor] as the target of a format's editing actions. */
class EditorTarget(
    private val editor: ExtensibleCodeEditor,
) : EditingTarget {
    override val text: String get() = editor.text
    override val selection: IndexRange get() = editor.selection
    override val editable: Boolean get() = editor.canApplyEdits
    override val indentStyle: IndentStyle get() = editor.indentStyle

    override fun apply(change: TextChange): Boolean = editor.applyEdits(change.edits, change.selection)
}
