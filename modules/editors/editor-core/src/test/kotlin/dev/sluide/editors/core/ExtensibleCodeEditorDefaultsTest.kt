package dev.sluide.editors.core

import dev.sluide.textediting.IndentStyle
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.layout.Region
import javafx.util.Subscription
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What an editor that implements only the required members of [ExtensibleCodeEditor] answers by default. */
class ExtensibleCodeEditorDefaultsTest {
    private val toolbarItems = mutableListOf<Node>()
    private var toolbarClosed = 0
    private val keyBindings = mutableListOf<KeyCombination>()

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

            override fun addKeyBinding(
                keys: KeyCombination,
                action: () -> Boolean,
            ): AutoCloseable {
                keyBindings += keys
                return AutoCloseable {}
            }

            override val canApplyEdits = true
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

    @Test
    fun `a first key binding is added as the others`() {
        val enter = KeyCodeCombination(KeyCode.ENTER)

        editor.addKeyBinding(enter, first = true) { true }

        assertEquals(listOf<KeyCombination>(enter), keyBindings)
    }

    @Test
    fun `edits with a selection are refused, paste and drop handlers are not asked, editable is canApplyEdits`() {
        assertFalse(editor.applyEdits(listOf(OffsetEdit(0, 0, "x")), IndexRange(0, 1)))
        assertEquals("{}", editor.text, "nothing changed")
        editor
            .addPasteHandler(
                object : PasteHandler {
                    override fun paste() = error("not asked")
                },
            ).close()
        editor.addFileDropHandler { _, _ -> error("not asked") }.close()
        assertTrue(editor.editableProperty.value)
        assertTrue(editor.textShownProperty.value)
    }

    @Test
    fun `a paste handler offers no paste without text by default`() {
        val handler =
            object : PasteHandler {
                override fun paste() = true
            }

        assertFalse(handler.canPasteWithoutText())
    }
}
