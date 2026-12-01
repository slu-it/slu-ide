package dev.sluide.ide.codeintelligence

import dev.sluide.ide.MainWindowUiFixture
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.ListView
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.stage.Popup
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The live checks of JSON and YAML editors in the main window (ADR 0196): `CodeIntelligenceWiring` registers the
 * sources of json-yaml. What a check finds is json-yaml's, what the editor shows is editor-intelligence's. Needs a
 * display: the overlay classes and the caret popup exist only in a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowJsonYamlChecksUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) {
        startView(stage)
    }

    private fun open(
        robot: FxRobot,
        name: String,
        text: String,
    ): CodeArea {
        val file = project.resolve(name).apply { writeText(text) }
        robot.interact {
            projectService.open(project)
            editorArea.open(file)
        }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size == 1) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        robot.interact { area.requestFocus() }
        eventually(robot) { assertTrue(area.isFocused, "the test needs the focus in the source") }
        return area
    }

    private fun underlined(robot: FxRobot): Boolean = robot.lookup(".diagnostic-warning").queryAll<Node>().isNotEmpty()

    private fun popupItems(): List<List<String>> =
        WaitForAsyncUtils
            .asyncFx<List<List<String>>> {
                Window
                    .getWindows()
                    .filterIsInstance<Popup>()
                    .filter { it.isShowing }
                    .flatMap { popup -> popup.content.filter { "caret-popup" in it.styleClass } }
                    .map { root -> (root.lookup(".caret-popup-list") as ListView<*>).items.map { it.toString() } }
            }.get()

    @Test
    fun `a json file with a repeated key shows the warning underline`(robot: FxRobot) {
        open(robot, "a.json", "{\"a\":1,\"a\":2}")

        eventually(robot) { assertTrue(underlined(robot), "underlined") }
    }

    @Test
    fun `Alt+Enter at a plain no in a yaml file lists Quote value`(robot: FxRobot) {
        val area = open(robot, "a.yaml", "country: no\n")
        eventually(robot) { assertTrue(underlined(robot), "checked") }
        robot.interact { area.moveTo(10) }

        robot.interact {
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, true, false))
        }

        eventually(robot) { assertTrue(popupItems().any { items -> items.any { "Quote value" in it } }, "Quote value") }
    }

    @Test
    fun `a txt file with the same text shows no underline when the yaml file of the window does`(robot: FxRobot) {
        val notes = project.resolve("notes.txt").apply { writeText("country: no\n") }
        robot.interact {
            projectService.open(project)
            editorArea.open(notes)
        }
        open(robot, "a.yaml", "country: no\n")
        eventually(robot) { assertTrue(underlined(robot), "the yaml editor was checked") }

        robot.interact { editorArea.open(notes) }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).isNotEmpty()) }
        // The yaml editor's underline above says that a check ran as long as the txt editor existed.
        WaitForAsyncUtils.sleep(500, TimeUnit.MILLISECONDS)

        assertFalse(underlined(robot), "the txt editor is not checked as YAML")
    }
}
