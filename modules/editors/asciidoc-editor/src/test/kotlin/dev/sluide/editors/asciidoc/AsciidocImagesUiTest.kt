package dev.sluide.editors.asciidoc

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.KotlinSampleViewer
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.press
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
import javafx.scene.input.KeyCode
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
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The list keys, the image features and the file drops of a real code view of an `.adoc` file as
 * [AsciidocEditingContribution] wires them (ADR 0212): Enter continues a list, the Image button opens the image
 * chooser and a drop writes AsciiDoc's links. The cases of each are `AsciidocListKeysTest`'s and
 * `AsciidocLinkSyntaxTest`'s, how the features decide is markup-editing's; here the dialogs are the real ones, so no
 * test opens one. Needs a display: key routing, the button, the source chooser and the drop point exist only in a shown
 * scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class AsciidocImagesUiTest {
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
        val view: FileView,
        val area: CodeArea,
    )

    /** A code view of `proj/guide.adoc` holding [text], with the editor extensions the contribution adds. */
    private fun show(
        robot: FxRobot,
        text: String,
    ): Shown {
        val project = Files.createDirectories(dir.resolve("proj"))
        val file = project.resolve("guide.adoc").apply { writeText(text) }
        val extensions = CodeEditorExtensions()
        contribution =
            fx {
                AsciidocEditingContribution(
                    ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList()),
                    BackgroundTasks(),
                    FakeAsciidocConversions(),
                ).contribute(
                    { extensions.add(it) },
                    { _, _ -> AutoCloseable {} },
                    { _, _ -> AutoCloseable {} },
                    { _, _, _ -> AutoCloseable {} },
                    { project },
                )
            }
        val view = fx<FileView> { KotlinSampleViewer().open(file) }
        robot.interact {
            container.children.setAll(view.node)
            view.host = host(extensions)
        }
        WaitForAsyncUtils.waitForFxEvents()
        return Shown(view, robot.lookup(".code-area").queryAs(CodeArea::class.java))
    }

    private fun host(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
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

    private fun popupLabels(): List<String> =
        Window
            .getWindows()
            .filterIsInstance<PopupWindow>()
            .filter { it.isShowing }
            .flatMap { it.scene.root.lookupAll("*") }
            .mapNotNull { (it as? Labeled)?.text }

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

    @Test
    fun `Enter in a list item continues the list`(robot: FxRobot) {
        val shown = show(robot, "* one")
        robot.select(shown, 5)

        robot.press(shown.area, KeyCode.ENTER)

        assertEquals("* one\n* ", shown.area.text)
    }

    @Test
    fun `the Image button opens the image chooser with Browse first`(robot: FxRobot) {
        val shown = show(robot, "x")
        robot.select(shown, 1)

        robot.interact { robot.lookup("#asciidoc-image").queryAs(Button::class.java).fire() }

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
    fun `a drop at a point over the text inserts an xref for an AsciiDoc file at the nearest offset`(robot: FxRobot) {
        val shown = show(robot, "hello world")
        val bounds = fx { shown.area.getCharacterBoundsOnScreen(6, 7).get() }
        val target = checkNotNull(fx { shown.view.fileDrop })

        robot.interact {
            assertTrue(target.drop(listOf(dir.resolve("proj/other chapter.adoc")), bounds.minX + 1, bounds.centerY))
        }

        assertEquals("hello xref:other%20chapter.adoc[other chapter.adoc]world", fx { shown.area.text })
    }
}
