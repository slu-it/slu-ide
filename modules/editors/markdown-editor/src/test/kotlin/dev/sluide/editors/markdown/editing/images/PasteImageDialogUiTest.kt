package dev.sluide.editors.markdown.editing.images

import javafx.scene.control.Button
import javafx.scene.control.Dialog
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The paste-image dialog's controls and buttons ([pasteImageDialog]), built but not shown: its fields, the inline
 * message that keeps it open, the result and the Choose button. Needs the toolkit: the controls cannot be created
 * without it. Nothing is shown, so no real dialog can block the FX thread.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PasteImageDialogUiTest {
    @Start
    fun start(stage: Stage) {}

    private val project = Path.of("/w/proj")
    private val defaults = PasteDefaults("pasted-1.png", project.resolve("docs/img"), project)

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private class Built(
        val dialog: Dialog<PasteTarget>,
    ) {
        val name get() = dialog.dialogPane.lookup("#paste-image-name") as TextField
        val folder get() = dialog.dialogPane.lookup("#paste-image-folder") as TextField
        val problem get() = dialog.dialogPane.lookup("#paste-image-problem") as Label
        val choose get() = dialog.dialogPane.lookup("#paste-image-choose") as Button
        val ok get() = dialog.dialogPane.buttonTypes.first { it.buttonData.isDefaultButton }
    }

    private fun build(
        chooseFolder: (javafx.stage.Window?, Path) -> Path? = { _, _ -> null },
        resolve: (String, String) -> TargetResult,
    ) = fx { Built(pasteImageDialog(null, defaults, resolve, chooseFolder)) }

    @Test
    fun `the fields start with the default name and the folder relative to the project, with the buttons`(
        robot: FxRobot,
    ) {
        val built = build { _, _ -> TargetResult.Invalid("") }
        val buttons =
            fx {
                built.dialog.dialogPane.buttonTypes
                    .map { it.text }
            }

        assertEquals("pasted-1.png", fx { built.name.text })
        assertEquals("docs/img", fx { built.folder.text })
        assertEquals(listOf("Save and Insert", "Cancel"), buttons)
        assertEquals("Paste Image", fx { built.dialog.title })
        assertNull(fx { built.dialog.headerText })
        assertFalse(fx { built.problem.isVisible }, "no message at first")
    }

    @Test
    fun `an invalid target shows its message and gives no result, a valid one is the result`(robot: FxRobot) {
        val target = PasteTarget("a.png", project.resolve("x"))
        var answer: TargetResult = TargetResult.Invalid("“a.png” already exists in this folder.")
        val asked = mutableListOf<Pair<String, String>>()
        val built =
            build { name, folder ->
                asked += name to folder
                answer
            }

        robot.interact {
            built.name.text = "a"
            built.folder.text = "x"
            (built.dialog.dialogPane.lookupButton(built.ok) as Button).fire()
        }
        assertEquals(listOf("a" to "x"), asked)
        assertEquals("“a.png” already exists in this folder.", fx { built.problem.text })
        assertTrue(fx { built.problem.isVisible })
        assertNull(fx { built.dialog.result }, "the dialog stays open without a result")

        robot.interact { built.name.text = "b" }
        assertFalse(fx { built.problem.isVisible }, "typing clears the message")

        answer = TargetResult.Valid(target)
        robot.interact { (built.dialog.dialogPane.lookupButton(built.ok) as Button).fire() }
        assertSame(target, fx { built.dialog.result })
    }

    @Test
    fun `Choose puts the picked folder, relative to the project, into the field`(robot: FxRobot) {
        var initial: Path? = null
        val built =
            build(
                chooseFolder = { _, from ->
                    initial = from
                    project.resolve("assets/shots")
                },
            ) { _, _ -> TargetResult.Invalid("") }

        robot.interact { built.choose.fire() }

        assertEquals(project.resolve("docs/img"), initial)
        assertEquals("assets/shots", fx { built.folder.text })
    }
}
