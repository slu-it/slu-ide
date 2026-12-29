package dev.sluide.editors.area

import javafx.beans.value.ObservableValue
import javafx.collections.FXCollections
import javafx.collections.ListChangeListener
import javafx.collections.ObservableSet

/**
 * The tabs of [editorTabs] marked for attention ([EditorArea.markForAttention]). One rule: a tab the user is looking
 * at carries no mark. That is a tab shown (selected on its side) while the window has the focus. So a shown tab in a
 * window without the focus can be marked, and loses the mark when the window gets the focus; so does a tab selected
 * meanwhile, e.g. by the app. A closed tab loses its mark too.
 */
internal class TabAttention(
    private val editorTabs: EditorTabs,
    private val windowFocused: ObservableValue<Boolean>,
) {
    val marked: ObservableSet<EditorTab> = FXCollections.observableSet()

    init {
        Side.entries.forEach { side -> editorTabs.selectedOf(side).subscribe { tab -> unmarkSeen(tab) } }
        windowFocused.subscribe { _ -> Side.entries.forEach { unmarkSeen(editorTabs.selectedOf(it).get()) } }
        editorTabs.tabs.addListener(
            ListChangeListener { change -> while (change.next()) marked.removeAll(change.removed.toSet()) },
        )
    }

    /** Marks [tab], unless the user is looking at it or it is not open. */
    fun mark(tab: EditorTab) {
        if (tab !in editorTabs.tabs || isSeen(tab)) return
        marked += tab
    }

    private fun isSeen(tab: EditorTab) =
        windowFocused.value && editorTabs.selectedOf(editorTabs.sideOf(tab)).get() === tab

    private fun unmarkSeen(tab: EditorTab?) {
        if (windowFocused.value) marked.remove(tab)
    }
}
