package dev.sluide.ide.codeintelligence

import dev.sluide.ide.MainWindowUiFixture
import javafx.scene.Node
import javafx.scene.control.Label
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The checks of Markdown sources in the main window (ADR 0206): `MarkdownEditingContribution` registers the broken-link
 * source with the window's intelligence and the word count status item with its editors. What a check finds is
 * `MarkdownLinkDiagnosticsTest`'s, what the editor shows is editor-intelligence's. Needs a display: the overlay classes
 * and the status bar exist only in a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowMarkdownChecksUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) {
        startView(stage)
    }

    private fun open(
        robot: FxRobot,
        name: String,
        text: String,
    ) {
        val file = project.resolve(name).apply { writeText(text) }
        robot.interact {
            projectService.open(project)
            editorArea.open(file)
        }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).isNotEmpty()) }
    }

    private fun underlined(robot: FxRobot): Boolean = robot.lookup(".diagnostic-warning").queryAll<Node>().isNotEmpty()

    @Test
    fun `a Markdown file with a link to a missing file shows the warning underline and the word count`(robot: FxRobot) {
        open(robot, "README.md", "See [the guide](missing.md) for more.")

        eventually(robot) { assertTrue(underlined(robot), "underlined") }
        eventually(robot) {
            val label = robot.lookup("#word-count-status").queryAllAs(Label::class.java).firstOrNull()
            assertTrue(label?.text == "5 words · < 1 min", "word count: ${label?.text}")
        }
    }

    @Test
    fun `a text file with the same link shows no underline when the Markdown file of the window does`(robot: FxRobot) {
        val notes = project.resolve("notes.txt").apply { writeText("See [the guide](missing.md) for more.") }
        robot.interact {
            projectService.open(project)
            editorArea.open(notes)
        }
        open(robot, "README.md", "See [the guide](missing.md) for more.")
        eventually(robot) { assertTrue(underlined(robot), "the Markdown editor was checked") }

        robot.interact { editorArea.open(notes) }
        eventually(robot) { assertTrue(robot.lookup(".code-area").queryAllAs(CodeArea::class.java).isNotEmpty()) }
        // The Markdown editor's underline above says that a check ran as long as the txt editor existed.
        WaitForAsyncUtils.sleep(500, TimeUnit.MILLISECONDS)

        assertFalse(underlined(robot), "the txt editor is not checked as Markdown")
    }
}
