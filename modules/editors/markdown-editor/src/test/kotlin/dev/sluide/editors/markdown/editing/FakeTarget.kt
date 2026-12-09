package dev.sluide.editors.markdown.editing

import dev.sluide.editors.markupediting.EditingTarget
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.applied
import dev.sluide.editors.markupediting.parseMarked
import dev.sluide.textediting.IndentStyle

/** An [EditingTarget] over [marked] text (see [parseMarked]) that records the change applied to it. */
internal class FakeTarget(
    marked: String,
    override val editable: Boolean = true,
    private val accepts: Boolean = true,
) : EditingTarget {
    override val text = parseMarked(marked).text
    override val selection = parseMarked(marked).selection
    override val indentStyle = IndentStyle(useTabs = false, size = 2)
    var change: TextChange? = null

    override fun apply(change: TextChange): Boolean {
        this.change = change
        return accepts
    }

    /** The text with the applied change and its selection marked, null when none was applied. */
    val result: String? get() = change?.let { applied(text, it) }
}
