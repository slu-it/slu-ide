package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.EditingTarget
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.applied
import dev.sluide.editors.markupediting.parseMarked
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange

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

/** A hook that records what it was asked and answers with [change] (an insertion of [mark] at 0 by default). */
internal class FakeHook(
    private val log: MutableList<String>,
    private val name: String,
    mark: String = name,
    private val change: TextChange? = TextChange(listOf(OffsetEdit(0, 0, mark)), IndexRange(mark.length, mark.length)),
) : EditingKeysHook {
    override fun enter(
        text: String,
        selection: IndexRange,
    ) = change.also { log += "$name.enter" }

    override fun tab(
        text: String,
        selection: IndexRange,
        outdent: Boolean,
    ) = change.also { log += "$name.tab(outdent=$outdent)" }
}
