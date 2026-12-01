package dev.sluide.ide.codeintelligence

import dev.sluide.ide.MainWindowUiFixture
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.input.Clipboard
import javafx.scene.layout.HBox
import javafx.stage.Stage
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The key paths of JSON and YAML editors in the main window (ADR 0197): `CodeIntelligenceWiring` registers the sources
 * that map json-yaml's index. What a path is, is json-yaml's and the mapping's; what the editor shows is
 * editor-intelligence's. Needs a display: the status bar and the context menu exist only in a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowJsonYamlPathsUiTest : MainWindowUiFixture() {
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

    /** The labels of the key path status item, separators included. */
    private fun crumbs(robot: FxRobot): List<String> =
        robot
            .lookup("#key-path-status")
            .queryAllAs(HBox::class.java)
            .flatMap { it.children.filterIsInstance<Label>().map(Label::getText) }

    @Test
    fun `a json file shows the path at the caret in the status bar and copies its jq path from the context menu`(
        robot: FxRobot,
    ) {
        val text = "{\"spec\": {\"items\": [1, {\"image\": \"x\"}]}}"
        val area = open(robot, "a.json", text)

        robot.interact { area.moveTo(text.indexOf("\"x\"") + 1) }

        eventually(robot) {
            assertEquals(
                listOf("spec", "›", "items", "›", "[1]", "›", "image"),
                crumbs(robot).filter { it.isNotEmpty() },
            )
        }
        val menu = WaitForAsyncUtils.asyncFx<ContextMenu> { area.contextMenu }.get()
        robot.interact {
            val bounds = area.localToScreen(area.boundsInLocal)
            menu.show(area, bounds.minX + 5, bounds.minY + 5)
        }
        val copy =
            WaitForAsyncUtils
                .asyncFx<Menu> {
                    menu.items.filterIsInstance<Menu>().single {
                        it.text ==
                            "Copy JSON Path"
                    }
                }.get()
        robot.interact { copy.items.first().fire() }
        robot.interact { menu.hide() }
        eventually(robot) { assertEquals(".spec.items[1].image", Clipboard.getSystemClipboard().string) }
    }

    @Test
    fun `a yaml file with two documents starts the path with the document`(robot: FxRobot) {
        val text = "a: 1\n---\nb:\n  c: 2\n"
        val area = open(robot, "a.yaml", text)

        robot.interact { area.moveTo(text.indexOf("2")) }

        eventually(robot) {
            assertEquals(listOf("doc 2", "›", "b", "›", "c"), crumbs(robot).filter { it.isNotEmpty() })
        }
    }

    @Test
    fun `a txt file with yaml text shows no path status when the yaml file of the window does`(robot: FxRobot) {
        val notes = project.resolve("notes.txt").apply { writeText("a:\n  b: 1\n") }
        robot.interact {
            projectService.open(project)
            editorArea.open(notes)
        }
        val text = "a:\n  b: 1\n"
        val area = open(robot, "a.yaml", text)
        robot.interact { area.moveTo(text.indexOf("1")) }
        eventually(robot) { assertEquals(listOf("a", "›", "b"), crumbs(robot).filter { it.isNotEmpty() }) }

        robot.interact { editorArea.open(notes) }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).isNotEmpty()) }
        // The yaml editor's crumbs above say that an index ran as long as the txt editor existed.
        WaitForAsyncUtils.sleep(500, TimeUnit.MILLISECONDS)

        assertEquals(emptyList(), crumbs(robot), "the txt editor has no key path status")
    }
}
