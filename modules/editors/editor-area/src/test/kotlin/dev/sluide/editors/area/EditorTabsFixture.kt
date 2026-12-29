package dev.sluide.editors.area

import javafx.beans.property.SimpleStringProperty
import javafx.collections.ListChangeListener
import javafx.scene.Group

/** What the tests of [EditorTabs] share: the tabs, tabs to open in them and what the sides show. */
internal abstract class EditorTabsFixture {
    protected val tabs = EditorTabs()

    protected class DisposableTab(
        name: String,
    ) : EditorTab {
        var disposed = 0

        override val title = SimpleStringProperty(name)
        override val tooltip = name
        override val content = Group()

        override fun dispose() {
            disposed++
        }
    }

    protected fun names() = tabs.tabs.map { it.title.value }

    /**
     * Opens tabs named [left] and [right] and moves the [right] ones to the right side. Each side then has its last tab
     * selected, and the right side is current.
     */
    protected fun sides(
        left: List<String>,
        right: List<String>,
    ): Map<String, DisposableTab> {
        val opened = (left + right).associateWith { DisposableTab(it).also(tabs::open) }
        right.forEach { tabs.moveTo(opened.getValue(it), Side.RIGHT) }
        return opened
    }

    protected fun names(side: Side) = tabs.tabsOf(side).map { it.title.value }

    protected fun selectedName(side: Side) =
        tabs
            .selectedOf(side)
            .get()
            ?.title
            ?.value

    /** Records the changes of [EditorTabs.tabs] [action] makes: "permutation", "removed n" or "added n". */
    protected fun listChanges(action: () -> Unit): List<String> {
        val changes = mutableListOf<String>()
        val listener =
            ListChangeListener<EditorTab> { change ->
                while (change.next()) {
                    changes +=
                        when {
                            change.wasPermutated() -> "permutation"
                            change.wasRemoved() -> "removed ${change.removedSize}"
                            else -> "added ${change.addedSize}"
                        }
                }
            }
        tabs.tabs.addListener(listener)
        action()
        tabs.tabs.removeListener(listener)
        return changes
    }
}
