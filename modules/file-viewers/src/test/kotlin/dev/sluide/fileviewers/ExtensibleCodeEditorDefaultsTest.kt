package dev.sluide.fileviewers

import dev.sluide.textediting.IndentStyle
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals

/** What an editor that implements only the required members of [ExtensibleCodeEditor] answers by default. */
class ExtensibleCodeEditorDefaultsTest {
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
        }

    @Test
    fun `the indent style is the default one`() {
        assertEquals(IndentStyle.DEFAULT, editor.indentStyle)
    }
}
