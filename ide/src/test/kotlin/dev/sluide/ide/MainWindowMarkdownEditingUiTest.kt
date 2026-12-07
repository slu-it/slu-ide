package dev.sluide.ide

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.PasteHandler
import dev.sluide.editors.core.press
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.image.WritableImage
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
import javafx.stage.Stage
import javafx.util.Subscription
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The window's contributions include the Markdown editing helpers (`MarkdownEditingContribution`, ADR 0206): one of the
 * extensions they add extends a Markdown editor with the formatting toolbar, the table parts and the image parts, and
 * the window's Reformat aligns a Markdown file's tables. Needs a display: the editor's key routing exists only in a
 * shown window.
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

        override val canApplyEdits: Boolean get() = true

        val pastes = mutableListOf<PasteHandler>()
        val drops = mutableListOf<(List<Path>, Int) -> Boolean>()
        val menus = mutableListOf<(EditorMenuTarget) -> List<MenuItem>>()

        override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {
            menus += items
        }

        override fun addPasteHandler(handler: PasteHandler): AutoCloseable {
            pastes += handler
            return AutoCloseable {}
        }

        override fun addFileDropHandler(handler: (files: List<Path>, offset: Int) -> Boolean): AutoCloseable {
            drops += handler
            return AutoCloseable {}
        }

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

    private fun extended(name: String): ToolbarRecorder {
        val editor = ToolbarRecorder(project.resolve(name))
        WaitForAsyncUtils
            .asyncFx {
                codeIntelligences.single().contributedExtensions.forEach { it.extend(editor) }
            }.get()
        return editor
    }

    private fun markdownGroups(name: String): List<Node> =
        extended(name).toolbarItems.filter { "markdown-edit-group" in it.styleClass }

    @Test
    fun `the image features reach a Markdown editor with the Image button, Paste Image, a paste and a drop handler`() {
        WaitForAsyncUtils
            .asyncFx {
                Clipboard.getSystemClipboard().setContent(
                    ClipboardContent().apply { putImage(WritableImage(2, 2)) },
                )
            }.get()
        val editor = extended("README.md")

        val buttons = editor.toolbarItems.flatMap { (it as? Parent)?.childrenUnmodifiable.orEmpty() }
        assertTrue(
            buttons.any { it.id == "markdown-image" && it.isVisible },
            "the Image button needs the insertImage hook",
        )
        // The URL paste of the editing extension and the image paste of the image extension.
        assertEquals(2, editor.pastes.size)
        assertEquals(1, editor.drops.size, "the image extension's drop handler")
        val insert =
            WaitForAsyncUtils
                .asyncFx<Menu> {
                    editor.menus
                        .single()(
                        EditorMenuTarget(0, 0),
                    ).filterIsInstance<Menu>()
                        .single { it.text == "Insert" }
                }.get()
        assertEquals(
            listOf("Image…", "Table…", "Paste Image…"),
            WaitForAsyncUtils
                .asyncFx<List<String>> {
                    insert.items.map { it.text }
                }.get(),
        )

        val text = extended("notes.txt")
        assertTrue(text.pastes.isEmpty() && text.drops.isEmpty(), "none for a text file")
        WaitForAsyncUtils.asyncFx { Clipboard.getSystemClipboard().clear() }.get()
    }

    @Test
    fun `a Markdown editor is extended with the formatting toolbar, other files are not`() {
        val groups = markdownGroups("README.md")
        assertTrue(groups.size == 4, "four groups for a Markdown file")
        val table = groups.flatMap { (it as Parent).childrenUnmodifiable }.single { it.id == "markdown-table" }
        assertTrue(table.isManaged, "the Table button shows: the contribution passes the table parts")
        assertTrue(markdownGroups("notes.txt").isEmpty(), "none for a text file")
    }

    @Test
    fun `Shortcut+Alt+L in a Markdown source aligns its tables`(robot: FxRobot) {
        val raw = "# Notes\n\n| a | b |\n|-|-|\n| 1 | 2 |\n"
        val file = project.resolve("notes.md").apply { writeText(raw) }
        robot.interact {
            projectService.open(project)
            editorArea.open(file)
        }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size == 1) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)

        robot.press(area, KeyCode.L, shortcut = true, alt = true)

        eventually(robot) { assertTrue(area.text != raw, "the text is reformatted") }
        assertEquals("# Notes\n\n| a   | b   |\n| --- | --- |\n| 1   | 2   |\n", area.text)
    }

    @Test
    fun `Read Aloud's editor extension is added after the contributed ones`() {
        // The toolbar items of a Markdown view sit in the order the extensions were added (ADR 0206); a Markdown view
        // itself is not in this fixture's viewers, so the order of the window's extensions is what is pinned.
        val extensions = checkNotNull(editorArea.windowServices.get(CodeEditorExtensions::class.java)).extensions
        val contributed = codeIntelligences.single().contributedExtensions
        val readAloud = extensions.indexOf(readAlouds.single().editorExtension)

        assertTrue(contributed.size >= 2, "the fixture's contributions add extensions")
        assertTrue(readAloud >= 0, "Read Aloud extends the editors")
        assertTrue(contributed.all { extensions.indexOf(it) in 0 until readAloud }, "Read Aloud is last")
    }
}
