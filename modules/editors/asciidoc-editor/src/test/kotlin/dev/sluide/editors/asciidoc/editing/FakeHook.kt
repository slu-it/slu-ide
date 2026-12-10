package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.TextChange
import javafx.scene.control.IndexRange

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
