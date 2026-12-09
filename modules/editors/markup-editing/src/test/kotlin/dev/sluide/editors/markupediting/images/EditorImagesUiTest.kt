package dev.sluide.editors.markupediting.images

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.KotlinSampleViewer
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.press
import dev.sluide.editors.markupediting.ImageEditorExtension
import dev.sluide.editors.markupediting.ImageSupport
import dev.sluide.projectdata.ProjectDataStore
import javafx.scene.Scene
import javafx.scene.control.Labeled
import javafx.scene.image.WritableImage
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The image features on a real code view (ADR 0206, 0211): one wiring test per connection from the paste key, the drop
 * target, Insert Image… and Paste Image… to [ImageSupport] (their decisions are `ImageSupportTest`'s), and that every
 * dialog belongs to the editor's window. Needs a display: the key routing, the system clipboard, the drop point and the
 * windows exist only in a shown scene. The dialogs are fakes, so that a broken path fails instead of blocking the FX
 * thread on a real dialog; the toolbar button and the menu that call [ImageSupport] are each format's own tests.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class EditorImagesUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private val dialogs = FakeDialogs()
    private val chooser = FakeChooser()
    private val executor = NamedThreads.single("markup-images-test")
    private lateinit var support: ImageSupport

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        executor.shutdown()
        WaitForAsyncUtils.asyncFx { Clipboard.getSystemClipboard().clear() }.get()
    }

    private class Shown(
        val view: FileView,
        val editor: ExtensibleCodeEditor,
        val area: CodeArea,
    )

    /** A code view of `proj/notes.doc` holding [text], whose window adds the image features. */
    private fun show(
        robot: FxRobot,
        text: String,
        clipboard: ImageClipboard = SystemImageClipboard,
        realChooser: Boolean = false,
    ): Shown {
        val project = Files.createDirectories(dir.resolve("proj"))
        val file = project.resolve("notes.doc").apply { writeText(text) }
        val folders =
            RememberedImageFolder(ProjectDataStore(dir.resolve("data"), dir.resolve("shared.json"), emptyList()))
        val background = TaskBackground(BackgroundTasks(), executor)
        support =
            if (realChooser) {
                ImageSupport({ project }, folders, dialogs, background, clipboard)
            } else {
                ImageSupport({ project }, folders, dialogs, background, clipboard, chooser = chooser.popup)
            }
        var editor: ExtensibleCodeEditor? = null
        val extensions =
            CodeEditorExtensions().apply {
                add(ImageEditorExtension(support, { true }, TestLinkSyntax()))
                add {
                    editor = it
                    null
                }
            }
        val view = fx<FileView> { KotlinSampleViewer().open(file) }
        robot.interact {
            container.children.setAll(view.node)
            view.host = host(extensions)
        }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        return Shown(view, checkNotNull(editor), area)
    }

    /** A window that has [extensions] for its code editors, and opens nothing. */
    private fun host(extensions: CodeEditorExtensions): FileViewHost =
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
        end: Int = start,
    ) = interact {
        shown.area.requestFocus()
        shown.area.selectRange(start, end)
    }

    private fun popupLabels(): List<String> =
        Window
            .getWindows()
            .filterIsInstance<PopupWindow>()
            .filter { it.isShowing }
            .flatMap { it.scene.root.lookupAll("*") }
            .mapNotNull { (it as? Labeled)?.text }

    private fun putImageOnClipboard(robot: FxRobot) =
        robot.interact {
            Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putImage(WritableImage(2, 2)) })
        }

    @Test
    fun `Insert Image scans the project and choosing a row inserts its link`(robot: FxRobot) {
        val shown = show(robot, "see x")
        Files.createDirectories(dir.resolve("proj/img"))
        Files.writeString(dir.resolve("proj/img/pic.png"), "x")
        robot.select(shown, 4, 5)

        robot.interact { support.insertImage(shown.editor) }
        await { chooser.calls.isNotEmpty() }

        val call = chooser.calls.single()
        assertEquals(listOf("Browse…", "img/pic.png"), call.choices.map { it.label })
        robot.interact { call.onChoose(1) }
        assertEquals("see ![pic](img/pic.png)", fx { shown.area.text })

        robot.interact { call.onChoose(0) }
        assertEquals(listOf(dir.resolve("proj")), dialogs.browsed, "Browse starts in the document's folder")
        assertSame(
            fx { container.scene.window },
            dialogs.owners.single(),
            "the file chooser belongs to the editor's window",
        )
    }

    @Test
    fun `without a chooser given, Insert Image shows the editors' source chooser with Browse first`(robot: FxRobot) {
        val shown = show(robot, "x", realChooser = true)
        robot.select(shown, 1)

        robot.interact { support.insertImage(shown.editor) }

        await { popupLabels().contains("Browse…") }
        robot.interact { Window.getWindows().filterIsInstance<PopupWindow>().forEach(PopupWindow::hide) }
    }

    @Test
    fun `Paste Image writes the clipboard image where the dialog says and inserts its link`(robot: FxRobot) {
        val shown = show(robot, "a ")
        robot.select(shown, 2)
        putImageOnClipboard(robot)
        val folder = dir.resolve("proj/assets")
        dialogs.target = { _, _ -> PasteTarget("shot.png", folder) }

        val item = assertNotNull(fx { support.insertItems(shown.editor).singleOrNull { it.text == "Paste Image…" } })
        robot.interact { item.fire() }
        await { shown.area.text.contains("![shot]") }

        assertEquals("a ![shot](assets/shot.png)", fx { shown.area.text })
        assertSame(fx { container.scene.window }, dialogs.owners.single(), "the dialog belongs to the editor's window")
        assertTrue(Files.size(folder.resolve("shot.png")) > 0)
    }

    @Test
    fun `Shortcut+V with only an image on the clipboard asks the paste dialog`(robot: FxRobot) {
        val shown = show(robot, "a ")
        robot.select(shown, 2)
        putImageOnClipboard(robot)

        robot.press(shown.area, KeyCode.V, shortcut = true)

        assertEquals(1, dialogs.asked.size)
        assertEquals("a ", fx { shown.area.text })
    }

    @Test
    fun `a drop at a point over the text inserts the links at the nearest offset`(robot: FxRobot) {
        val shown = show(robot, "hello world")
        val bounds = fx { shown.area.getCharacterBoundsOnScreen(6, 7).get() }
        val file = dir.resolve("proj/pic.png")

        val target = checkNotNull(fx { shown.view.fileDrop })
        robot.interact { assertTrue(target.drop(listOf(file), bounds.minX + 1, bounds.centerY)) }

        assertEquals("hello ![pic](pic.png)world", fx { shown.area.text })
    }

    @Test
    fun `an unreadable clipboard image is reported to the editor's window`(robot: FxRobot) {
        val shown = show(robot, "a ", clipboard = FakeClipboard(image = true, unreadable = true))
        robot.select(shown, 2)

        robot.press(shown.area, KeyCode.V, shortcut = true)

        assertEquals(listOf("The clipboard image could not be read."), dialogs.errors)
        assertSame(fx { container.scene.window }, dialogs.owners.single(), "the alert belongs to the editor's window")
        assertTrue(dialogs.asked.isEmpty())
    }

    @Test
    fun `a name taken while the image is written is reported to the editor's window, nothing is inserted`(
        robot: FxRobot,
    ) {
        val shown = show(robot, "a ")
        robot.select(shown, 2)
        putImageOnClipboard(robot)
        val folder = Files.createDirectories(dir.resolve("proj/assets"))
        dialogs.target = { _, _ ->
            Files.writeString(folder.resolve("shot.png"), "mine")
            PasteTarget("shot.png", folder)
        }

        robot.press(shown.area, KeyCode.V, shortcut = true)
        await { dialogs.errors.isNotEmpty() }

        assertEquals("mine", Files.readString(folder.resolve("shot.png")))
        assertSame(fx { container.scene.window }, dialogs.owners.last(), "the alert belongs to the editor's window")
        assertEquals("a ", fx { shown.area.text })
    }

    @Test
    fun `a saved image of an editor that got locked meanwhile is announced in the editor's window`(robot: FxRobot) {
        val shown = show(robot, "a ")
        robot.select(shown, 2)
        putImageOnClipboard(robot)
        val folder = dir.resolve("proj/assets")
        dialogs.target = { _, _ -> PasteTarget("shot.png", folder) }
        // The worker is busy, so the save waits until the editor is locked.
        val release = CountDownLatch(1)
        executor.execute { release.await(10, TimeUnit.SECONDS) }

        robot.press(shown.area, KeyCode.V, shortcut = true)
        val lock = fx { shown.editor.lock() }
        release.countDown()
        await { dialogs.infos.isNotEmpty() }

        assertEquals(listOf("The image was saved as ${folder.resolve("shot.png")}, without a link."), dialogs.infos)
        assertSame(fx { container.scene.window }, dialogs.owners.last(), "the message belongs to the editor's window")
        assertEquals("a ", fx { shown.area.text })
        fx { lock.close() }
    }
}
