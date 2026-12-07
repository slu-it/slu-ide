package dev.sluide.editors.area

import dev.sluide.editors.core.DiffFileView
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.TextDiff
import javafx.beans.property.SimpleStringProperty
import javafx.scene.Group
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class ShownViewsTest {
    private val tabs = EditorTabs()

    private class PlainView : FileView {
        override val node = Group()

        override fun reload() {}
    }

    private class PlainDiff : DiffFileView {
        override val node = Group()

        override fun reload() {}

        override fun show(diff: TextDiff) {}
    }

    private class ToolTab(
        name: String,
    ) : EditorTab {
        override val title = SimpleStringProperty(name)
        override val tooltip = name
        override val content = Group()
    }

    private fun open(
        name: String,
        view: FileView,
    ) = tabs.open(Path.of("/project", name), view)

    @Test
    fun `the shown views are those of each side's selected file tab, the diff instead of its editor`() {
        val hidden = PlainView()
        val left = PlainView()
        val right = PlainView()
        open("hidden.txt", hidden)
        val leftTab = open("left.txt", left)
        val rightTab = open("right.txt", right)
        tabs.moveTo(rightTab, Side.RIGHT)
        tabs.open(ToolTab("terminal"))
        tabs.select(leftTab)
        assertEquals(listOf(left, right), tabs.shownViews())

        val diff = PlainDiff()
        leftTab.diffView = diff
        assertEquals(listOf<FileView>(diff, right), tabs.shownViews())
    }

    @Test
    fun `no tab shows no view, and a selected tool tab none`() {
        assertEquals(emptyList(), tabs.shownViews())
        tabs.open(ToolTab("terminal"))
        assertEquals(emptyList(), tabs.shownViews())
    }
}
