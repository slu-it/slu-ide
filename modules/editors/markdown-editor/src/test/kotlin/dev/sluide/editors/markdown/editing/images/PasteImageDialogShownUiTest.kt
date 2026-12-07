package dev.sluide.editors.markdown.editing.images

import javafx.event.ActionEvent
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.Dialog
import javafx.scene.control.DialogPane
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.GridPane
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The paste-image dialog really shown ([pasteImageDialog] with `show`, never `showAndWait`) and [FxImageDialogs]' alerts
 * and paste dialog, driven from a modal loop that the test ends with the dialog's own buttons: owner, layout, focus,
 * stylesheet, and what its buttons do. Needs a display. The file and folder choosers are the system's: no test can
 * drive them headless.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PasteImageDialogShownUiTest {
    private lateinit var owner: Stage

    @Start
    fun start(stage: Stage) {
        owner = stage
        stage.scene = Scene(StackPane(), 300.0, 200.0)
        stage.show()
    }

    @AfterEach
    fun closeDialogs() {
        WaitForAsyncUtils
            .asyncFx {
                Window
                    .getWindows()
                    .filterIsInstance<Stage>()
                    .filter { it !== owner && it.isShowing }
                    .forEach { it.close() }
            }.get()
    }

    private val project = Path.of("/w/proj")
    private val defaults = PasteDefaults("pasted-1.png", project.resolve("docs/img"), project)

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun showDialog(
        robot: FxRobot,
        defaults: PasteDefaults = this.defaults,
        resolve: (String, String) -> TargetResult = { _, _ -> TargetResult.Invalid("no") },
        chooseFolder: (Window?, Path) -> Path? = { _, _ -> null },
    ): Dialog<PasteTarget> {
        val dialog = fx { pasteImageDialog(owner, defaults, resolve, chooseFolder) }
        robot.interact { dialog.show() }
        return dialog
    }

    private fun Dialog<*>.find(id: String) = dialogPane.lookup("#$id")

    @Test
    fun `the dialog belongs to the owner, has no header, the stylesheet and a fixed minimum height`(robot: FxRobot) {
        val dialog = showDialog(robot)

        assertSame(owner, fx { dialog.owner })
        assertNull(fx { dialog.headerText })
        assertTrue(fx { dialog.dialogPane.stylesheets.any { it.endsWith("paste-image.css") } })
        assertEquals(Region.USE_PREF_SIZE, fx { dialog.dialogPane.minHeight })
    }

    @Test
    fun `the fields are laid out in a grid, the name field has the focus with its stem selected`(robot: FxRobot) {
        val dialog = showDialog(robot)
        val name = fx { dialog.find("paste-image-name") as TextField }
        val folder = fx { dialog.find("paste-image-folder") as TextField }
        val choose = fx { dialog.find("paste-image-choose") as Button }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { name.isFocused } }
        assertEquals("pasted-1", fx { name.selectedText })
        val grid = fx { name.parent as GridPane }
        fx {
            assertEquals(8.0, grid.hgap)
            assertEquals(8.0, grid.vgap)
            assertEquals(8.0, grid.padding.top)
            assertEquals(
                listOf("Name", "Folder"),
                grid.children
                    .filterIsInstance<Label>()
                    .filter { it.id == null }
                    .map { it.text },
            )
            assertEquals(1, GridPane.getColumnIndex(name))
            assertEquals(2, GridPane.getColumnSpan(name))
            assertEquals(0, GridPane.getRowIndex(name))
            assertEquals(1, GridPane.getRowIndex(folder))
            assertEquals(2, GridPane.getColumnIndex(choose))
            assertEquals(Priority.ALWAYS, GridPane.getHgrow(folder))
            assertEquals(Priority.ALWAYS, GridPane.getHgrow(name))
            assertEquals(28, folder.prefColumnCount)
            assertFalse(choose.isFocusTraversable)
        }
    }

    @Test
    fun `the message is wrapped, styled, takes room only while it has text, and typing in either field clears it`(
        robot: FxRobot,
    ) {
        val dialog = showDialog(robot)
        val problem = fx { dialog.find("paste-image-problem") as Label }
        val name = fx { dialog.find("paste-image-name") as TextField }
        val folder = fx { dialog.find("paste-image-folder") as TextField }
        fx {
            assertTrue(problem.isWrapText)
            assertTrue("paste-image-problem" in problem.styleClass)
            assertFalse(problem.isManaged)
            problem.text = "bad"
            assertTrue(problem.isManaged)
            name.text = "other"
            assertEquals("", problem.text)
            problem.text = "bad"
            folder.text = "other"
            assertEquals("", problem.text)
        }
    }

    @Test
    fun `Choose passes the dialog's window and the typed folder, from the project or else the default folder`(
        robot: FxRobot,
    ) {
        val seen = mutableListOf<Pair<Window?, Path>>()
        val dialog =
            showDialog(robot, chooseFolder = { window, from ->
                seen += window to from
                null
            })
        val choose = fx { dialog.find("paste-image-choose") as Button }
        robot.interact { choose.fire() }
        assertSame(fx { dialog.dialogPane.scene.window }, seen.single().first)
        assertEquals(project.resolve("docs/img"), seen.single().second)

        val loose = PasteDefaults("a.png", Path.of("/w/loose/img"), null)
        val other =
            showDialog(
                robot,
                defaults = loose,
                chooseFolder = { window, from ->
                    seen += window to from
                    null
                },
            )
        robot.interact { (fx { other.find("paste-image-choose") as Button }).fire() }
        assertEquals(Path.of("/w/loose/img"), seen.last().second)
    }

    @Test
    fun `an invalid answer consumes the press, a valid one does not, and only Save and Insert gives the result`(
        robot: FxRobot,
    ) {
        var answer: TargetResult = TargetResult.Invalid("no")
        val target = PasteTarget("a.png", project)
        val dialog = showDialog(robot, resolve = { _, _ -> answer })
        val ok =
            fx { dialog.dialogPane.lookupButton(dialog.dialogPane.buttonTypes.first { it.buttonData.isDefaultButton }) }

        // A handler runs only for a press that no filter consumed.
        var reached = 0
        ok.addEventHandler(ActionEvent.ACTION) { reached++ }
        robot.interact { Event.fireEvent(ok, ActionEvent()) }
        assertEquals(0, reached, "the invalid answer consumed the press")

        answer = TargetResult.Valid(target)
        robot.interact { Event.fireEvent(ok, ActionEvent()) }
        assertEquals(1, reached, "the valid answer let it through")
        val converter = fx { dialog.resultConverter }
        assertSame(target, fx { converter.call(dialog.dialogPane.buttonTypes.first { it.buttonData.isDefaultButton }) })
        assertNull(fx { converter.call(ButtonType.CANCEL) })
    }

    // --- FxImageDialogs, whose dialogs block until the user answers

    private fun alertStage(): Stage? =
        fx { Window.getWindows().filterIsInstance<Stage>().firstOrNull { it !== owner && it.isShowing } }

    private fun awaitStage(): Stage {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { alertStage() != null }
        return assertNotNull(alertStage())
    }

    @Test
    fun `an error and an info alert show the message, own to the window and have no header`(robot: FxRobot) {
        FxImageDialogs().apply {
            robot.interact { javafx.application.Platform.runLater { showError(owner, "boom") } }
            val error = awaitStage()
            fx {
                val pane = error.scene.root as DialogPane
                assertEquals("boom", pane.contentText)
                assertNull(pane.headerText)
                assertEquals("Paste Image", error.title)
                assertSame(owner, error.owner)
                assertTrue("alert" in pane.styleClass && "error" in pane.styleClass)
                (pane.lookupButton(ButtonType.OK) as Button).fire()
            }
            WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { alertStage() == null }

            robot.interact { javafx.application.Platform.runLater { showInfo(owner, "fine") } }
            val info = awaitStage()
            fx {
                val pane = info.scene.root as DialogPane
                assertEquals("fine", pane.contentText)
                assertTrue("information" in pane.styleClass)
                (pane.lookupButton(ButtonType.OK) as Button).fire()
            }
        }
    }

    @Test
    fun `the paste dialog of the real dialogs returns the confirmed target`(robot: FxRobot) {
        var result: PasteTarget? = null
        val target = PasteTarget("a.png", project)
        robot.interact {
            javafx.application.Platform.runLater {
                result = FxImageDialogs().askPasteTarget(owner, defaults) { _, _ -> TargetResult.Valid(target) }
            }
        }
        val stage = awaitStage()
        fx {
            val pane = stage.scene.root as DialogPane
            (pane.lookupButton(pane.buttonTypes.first { it.buttonData.isDefaultButton }) as Button).fire()
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { result != null }
        assertSame(target, result)
    }
}
