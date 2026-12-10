package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.RecordingEditor
import javafx.scene.Scene
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * The question of Insert > Source Block… ([sourceLanguageDialog]): its texts and its owner window. It is never shown
 * here, because a real dialog blocks the FX thread; `AsciidocEditingUiTest` replaces the question with a fake. Needs a
 * display: a dialog and its owner window exist only in a toolkit with a stage.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class SourceLanguageDialogUiTest {
    private val owner = StackPane()
    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(owner, 300.0, 200.0)
        stage.show()
    }

    @Test
    fun `the dialog asks for the language, with no header, and belongs to the editor's window`(robot: FxRobot) {
        robot.interact {
            val dialog = sourceLanguageDialog(RecordingEditor(popupOwner = owner))

            assertEquals("Source Block", dialog.title)
            assertNull(dialog.headerText)
            assertEquals("Language (empty for none):", dialog.contentText)
            assertSame(stage, dialog.owner)
        }
    }

    @Test
    fun `the dialog has no owner when the editor has no popup owner, no scene or no window`(robot: FxRobot) {
        robot.interact {
            assertNull(sourceLanguageDialog(RecordingEditor()).owner)
            assertNull(sourceLanguageDialog(RecordingEditor(popupOwner = Region())).owner, "a node outside a scene")
            val inScene = Region()
            Scene(inScene)
            assertNull(sourceLanguageDialog(RecordingEditor(popupOwner = inScene)).owner, "a scene outside a window")
        }
    }
}
