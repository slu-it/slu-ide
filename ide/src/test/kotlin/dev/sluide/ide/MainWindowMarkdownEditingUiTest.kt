package dev.sluide.ide

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.stage.Stage
import javafx.util.Subscription
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The window's contributions include the Markdown editing helpers (`MarkdownEditingContribution`, ADR 0206): one of the
 * extensions they add extends a Markdown editor with the formatting toolbar. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowMarkdownEditingUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** An editor of [file] that records the toolbar items added to it. */
    private class ToolbarRecorder(
        file: Path,
    ) : ExtensibleCodeEditor {
        override val file = SimpleObjectProperty(file)
        val toolbarItems = mutableListOf<Node>()

        override val lineCount: Int get() = 1

        override fun lineText(line: Int) = ""

        override val shownLines: IntRange get() = IntRange.EMPTY

        override fun onShownLinesChanged(action: () -> Unit) = Subscription.EMPTY

        override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {}

        override fun addToolbarItems(nodes: List<Node>): AutoCloseable {
            toolbarItems += nodes
            return AutoCloseable {}
        }

        override fun addGutterColumn(
            width: Double,
            column: (paragraph: Int) -> Node?,
        ) {}

        override fun refreshGutter() {}
    }

    private fun markdownGroups(name: String): List<Node> {
        val editor = ToolbarRecorder(project.resolve(name))
        WaitForAsyncUtils
            .asyncFx {
                codeIntelligences.single().contributedExtensions.forEach { it.extend(editor) }
            }.get()
        return editor.toolbarItems.filter { "markdown-edit-group" in it.styleClass }
    }

    @Test
    fun `a Markdown editor is extended with the formatting toolbar, other files are not`() {
        assertTrue(markdownGroups("README.md").size == 4, "four groups for a Markdown file")
        assertTrue(markdownGroups("notes.txt").isEmpty(), "none for a text file")
    }
}
