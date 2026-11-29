package dev.sluide.ide.codeintelligence

import dev.sluide.ide.MainWindowUiFixture
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Reformat of JSON and YAML editors in the main window (ADR 0198): `CodeIntelligenceWiring` registers the format
 * sources, so the editor's context menu offers Reformat File. What a reformat writes is json-yaml's. Needs a display:
 * the context menu exists only in a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowJsonYamlFormatUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) {
        startView(stage)
    }

    private fun reformat(
        robot: FxRobot,
        name: String,
        text: String,
    ) {
        val file = project.resolve(name).apply { writeText(text) }
        robot.interact {
            projectService.open(project)
            editorArea.open(file)
        }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size == 1) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        robot.interact { area.requestFocus() }
        eventually(robot) { assertTrue(area.isFocused, "the test needs the focus in the source") }
        val menu = WaitForAsyncUtils.asyncFx<ContextMenu> { area.contextMenu }.get()
        robot.interact {
            val bounds = area.localToScreen(area.boundsInLocal)
            menu.show(area, bounds.minX + 5, bounds.minY + 5)
        }
        val item = WaitForAsyncUtils.asyncFx<MenuItem?> { menu.items.firstOrNull { it.text == "Reformat File" } }.get()
        assertNotNull(item, "Reformat File in the context menu")
        robot.interact { item.fire() }
        robot.interact { menu.hide() }
    }

    @Test
    fun `Reformat File in the context menu of a json file lays it out`(robot: FxRobot) {
        val text = formatted(robot, "a.json", "{\"a\":[1,2]}")

        assertEquals("{\n    \"a\": [\n        1,\n        2\n    ]\n}", text)
    }

    @Test
    fun `Reformat File in the context menu of a yaml file lays it out`(robot: FxRobot) {
        val text = formatted(robot, "a.yaml", "a:   1\nb:\n    c:  2\n")

        assertEquals("a: 1\nb:\n    c: 2\n", text)
    }

    /** The text of the editor once the reformat has run off the FX thread: polled until it differs from the input. */
    private fun formatted(
        robot: FxRobot,
        name: String,
        text: String,
    ): String {
        reformat(robot, name, text)
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        eventually(robot) { assertTrue(area.text != text, "the text is reformatted") }
        return area.text
    }
}
