package dev.sluide.editors.core

import dev.sluide.textediting.IndentStyle
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem
import javafx.scene.layout.Region
import javafx.util.Subscription
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What an editor that implements only the required members of [ExtensibleCodeEditor] answers by default. */
class ExtensibleCodeEditorDefaultsTest {
    private val toolbarItems = mutableListOf<Node>()
    private var toolbarClosed = 0

    private val editor =
        object : ExtensibleCodeEditor {
            override val file = SimpleObjectProperty(Path.of("a.json"))
            override val lineCount = 1
            override val shownLines = IntRange.EMPTY

            override fun lineText(line: Int) = "{}"

            override fun onShownLinesChanged(action: () -> Unit) = Subscription {}

            override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {}

            override fun addGutterColumn(
                width: Double,
                column: (paragraph: Int) -> Node?,
            ) {}

            override fun refreshGutter() {}

            override fun addToolbarItems(nodes: List<Node>): AutoCloseable {
                toolbarItems += nodes
                return AutoCloseable { toolbarClosed++ }
            }
        }

    @Test
    fun `the indent style is the default one`() {
        assertEquals(IndentStyle.DEFAULT, editor.indentStyle)
    }

    @Test
    fun `the selection is empty at the start, the text does not own the focus and nothing is a find match`() {
        assertEquals(IndexRange(0, 0), editor.selectionProperty.value)
        assertFalse(editor.textFocusOwnerProperty.value)
        assertFalse(editor.isFindMatch(IndexRange(0, 0)))
    }

    @Test
    fun `the host opens nothing and the saved text is the text`() {
        assertFalse(editor.hostProperty.value.openFile(Path.of("b.json")))
        assertEquals("{}", editor.savedTextProperty.value)
    }

    @Test
    fun `trailing toolbar items are added as the others`() {
        val item = Region()

        editor.addToolbarItems(listOf(item), trailing = true).close()

        assertEquals(listOf<Node>(item), toolbarItems)
        assertEquals(1, toolbarClosed)
    }
}
