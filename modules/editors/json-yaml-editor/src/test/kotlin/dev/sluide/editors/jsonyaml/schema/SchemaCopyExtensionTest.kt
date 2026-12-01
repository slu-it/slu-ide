package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.scene.layout.Region
import javafx.util.Subscription
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** The lock and banner of [SchemaCopyExtension] on an editor that only records what it is asked. */
class SchemaCopyExtensionTest {
    private val folder = Path.of("/w/schema-copies")
    private val copy = folder.resolve("package.json.json")
    private val other = Path.of("/w/package.json")

    private class FakeEditor(
        file: Path,
    ) : ExtensibleCodeEditor {
        override val file = SimpleObjectProperty(file)
        var locks = 0
        var banners = 0

        override val lineCount: Int get() = 1

        override fun lineText(line: Int) = ""

        override val text: String get() = ""

        override val shownLines: IntRange get() = IntRange.EMPTY

        override fun onShownLinesChanged(action: () -> Unit) = Subscription.EMPTY

        override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {}

        override fun addGutterColumn(
            width: Double,
            column: (paragraph: Int) -> Node?,
        ) {}

        override fun refreshGutter() {}

        override fun onTextChanged(action: () -> Unit) = Subscription.EMPTY

        override fun readOnlyLock(): AutoCloseable {
            locks++
            return AutoCloseable { locks-- }
        }

        override fun addBanner(node: Node): AutoCloseable {
            banners++
            return AutoCloseable { banners-- }
        }

        override fun moveCaret(offset: Int) {}
    }

    private val messages = mutableListOf<String>()
    private val copies = SchemaCopies(folder)

    private fun extension() =
        SchemaCopyExtension(copies) {
            messages += it
            Region()
        }

    @Test
    fun `a file in the copies folder is locked and shows the banner with its name`() {
        val editor = FakeEditor(copy)

        extension().extend(editor)

        assertEquals(1, editor.locks)
        assertEquals(1, editor.banners)
        assertEquals(listOf("A copy of the JSON Schema for package.json. Read-only."), messages)
    }

    @Test
    fun `a file elsewhere is not locked`() {
        val editor = FakeEditor(other)

        extension().extend(editor)

        assertEquals(0, editor.locks)
        assertEquals(0, editor.banners)
    }

    @Test
    fun `a file that moves in or out of the folder is locked or released, closing releases`() {
        val editor = FakeEditor(other)
        val binding = extension().extend(editor)

        editor.file.value = copy
        assertEquals(1, editor.locks)
        assertEquals(1, editor.banners)

        editor.file.value = folder.resolve("other.json")
        assertEquals(1, editor.locks, "still one lock, not two")
        assertEquals(1, editor.banners)

        editor.file.value = other
        assertEquals(0, editor.locks)
        assertEquals(0, editor.banners)

        editor.file.value = copy
        binding.close()
        assertEquals(0, editor.locks)
        assertEquals(0, editor.banners)

        editor.file.value = other
        editor.file.value = copy
        assertEquals(0, editor.locks, "a closed binding no longer follows the file")
        assertEquals(0, editor.banners)
    }
}
