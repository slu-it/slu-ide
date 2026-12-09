package dev.sluide.editors.markdown.editing.images

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.markdown.MarkdownEditingContribution
import dev.sluide.editors.markdown.markdownViewWith
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.projectdata.ProjectDataStore
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Labeled
import javafx.scene.control.Menu
import javafx.scene.image.WritableImage
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.PickResult
import javafx.scene.layout.StackPane
import javafx.stage.PopupWindow
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The image features of a real Markdown view as [MarkdownEditingContribution] wires them (ADR 0206, 0211): the Image
 * button and the Insert menu call the window's image features, and a drop writes Markdown's links. How the features
 * decide and which window their dialogs belong to is markup-editing's (`ImageSupportTest`, `EditorImagesUiTest`); here
 * the dialogs are the real ones, so no test opens one. Needs a display: the button, the menu, the source chooser and the
 * drop point exist only in a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownImagesUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private var contribution: AutoCloseable? = null

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        contribution?.close()
        WaitForAsyncUtils
            .asyncFx {
                Window.getWindows().filterIsInstance<PopupWindow>().forEach { it.hide() }
                Clipboard.getSystemClipboard().clear()
            }.get()
    }

    private class Shown(
        val view: PreviewFileView,
        val area: CodeArea,
    )

    /** A Markdown view of `proj/README.md` holding [markdown], with the editor extensions the contribution adds. */
    private fun show(
        robot: FxRobot,
        markdown: String,
    ): Shown {
        val project = Files.createDirectories(dir.resolve("proj"))
        val file = project.resolve("README.md").apply { writeText(markdown) }
        val extensions = CodeEditorExtensions()
        contribution =
            fx {
                MarkdownEditingContribution(
                    ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList()),
                    BackgroundTasks(),
                ).contribute(
                    { extensions.add(it) },
                    { _, _ -> AutoCloseable {} },
                    { _, _ -> AutoCloseable {} },
                    { _, _, _ -> AutoCloseable {} },
                    { project },
                )
            }
        val opened = markdownViewWith(robot, file, extensions) { container.children.setAll(it) }
        return Shown(opened.view, opened.area)
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun await(condition: () -> Boolean) = WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx(condition) }

    private fun FxRobot.select(
        shown: Shown,
        start: Int,
    ) = interact {
        shown.area.requestFocus()
        shown.area.selectRange(start, start)
    }

    private fun FxRobot.insertMenu(shown: Shown): Menu {
        interact {
            val screen = shown.area.localToScreen(5.0, 5.0)
            Event.fireEvent(
                shown.area,
                ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    5.0,
                    5.0,
                    screen.x,
                    screen.y,
                    false,
                    PickResult(shown.area, 5.0, 5.0),
                ),
            )
        }
        val menu: ContextMenu = checkNotNull(fx { shown.area.contextMenu })
        return fx { menu.items.filterIsInstance<Menu>().single { it.text == "Insert" } }
    }

    private fun popupLabels(): List<String> =
        Window
            .getWindows()
            .filterIsInstance<PopupWindow>()
            .filter { it.isShowing }
            .flatMap { it.scene.root.lookupAll("*") }
            .mapNotNull { (it as? Labeled)?.text }

    @Test
    fun `the Image button opens the image chooser with Browse first`(robot: FxRobot) {
        val shown = show(robot, "x")
        robot.select(shown, 1)

        robot.interact { robot.lookup("#markdown-image").queryAs(Button::class.java).fire() }

        await { popupLabels().contains("Browse…") }
    }

    @Test
    fun `the Insert menu offers Paste Image while the clipboard holds an image`(robot: FxRobot) {
        val shown = show(robot, "a ")
        robot.interact {
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putImage(WritableImage(2, 2)) })
        }

        val insert = robot.insertMenu(shown)

        assertNotNull(fx { insert.items.singleOrNull { it.text == "Paste Image…" } })
        robot.interact { shown.area.contextMenu.hide() }
    }

    @Test
    fun `a drop at a point over the text inserts Markdown links at the nearest offset`(robot: FxRobot) {
        val shown = show(robot, "hello world")
        val bounds = fx { shown.area.getCharacterBoundsOnScreen(6, 7).get() }
        val folder = Files.createDirectories(dir.resolve("proj/my docs"))

        val target = checkNotNull(fx { shown.view.fileDrop })
        robot.interact {
            assertTrue(target.drop(listOf(dir.resolve("proj/pic.png"), folder), bounds.minX + 1, bounds.centerY))
        }

        assertEquals("hello ![pic](pic.png)\n[my docs](<my docs/>)world", fx { shown.area.text })
    }
}
