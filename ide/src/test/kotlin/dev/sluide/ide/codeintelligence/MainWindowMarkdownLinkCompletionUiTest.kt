package dev.sluide.ide.codeintelligence

import dev.sluide.ide.MainWindowUiFixture
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.Labeled
import javafx.scene.control.ListView
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.text.Text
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
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The completion of link destinations in Markdown editors of the main window (ADR 0206): `MarkdownEditingContribution`
 * registers `MarkdownLinkCompletionSource` with the window's intelligence. What the source offers is the markdown-editor
 * module's, what the popup does is editor-intelligence's. Needs a display: the typed key, focus and the popup window
 * exist only in a shown scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowMarkdownLinkCompletionUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) {
        startView(stage)
    }

    private fun open(
        robot: FxRobot,
        name: String,
    ): CodeArea {
        project.resolve("img").createDirectories()
        project.resolve("notes.md").writeText("# Notes\n")
        val file = project.resolve(name).apply { writeText("") }
        robot.interact {
            projectService.open(project)
            editorArea.open(file)
        }
        eventually(robot) { assertEquals(1, robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size) }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        robot.interact { area.requestFocus() }
        eventually(robot) { assertTrue(area.isFocused, "the test needs the focus in the source") }
        return area
    }

    private fun typeText(
        robot: FxRobot,
        area: CodeArea,
        text: String,
    ) {
        for (character in text) {
            robot.interact {
                Event.fireEvent(
                    area,
                    KeyEvent(
                        KeyEvent.KEY_TYPED,
                        character.toString(),
                        "",
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false,
                    ),
                )
            }
        }
    }

    private fun completionPopups(): List<Popup> =
        WaitForAsyncUtils
            .asyncFx<List<Popup>> {
                Window.getWindows().filterIsInstance<Popup>().filter { popup ->
                    popup.isShowing && popup.content.any { "caret-popup" in it.styleClass }
                }
            }.get()

    /** Every text the single popup shows: the list's items and the texts of all its nodes. */
    @Suppress("UNCHECKED_CAST")
    private fun shownTexts(): List<String>? =
        completionPopups().singleOrNull()?.let { popup ->
            WaitForAsyncUtils
                .asyncFx<List<String>> {
                    val root = popup.content.single()
                    val list = root.lookup(".caret-popup-list") as ListView<Any>
                    val nodes: List<Node> = listOf(root) + root.lookupAll("*")
                    list.items.map { it.toString() } +
                        nodes.mapNotNull { (it as? Labeled)?.text ?: (it as? Text)?.text }
                }.get()
        }

    @Test
    fun `typing the opening parenthesis of a link in a Markdown editor lists the folder, and Enter takes the folder`(
        robot: FxRobot,
    ) {
        val area = open(robot, "README.md")

        typeText(robot, area, "[x](")
        eventually(
            robot,
        ) { assertTrue(shownTexts().orEmpty().any { it.contains("notes.md") }, "the popup shows notes.md") }

        assertTrue(shownTexts().orEmpty().any { it.contains("img/") }, "and the folder: ${shownTexts()}")
        robot.interact {
            Event.fireEvent(area, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }

        assertEquals("[x](img/", WaitForAsyncUtils.asyncFx<String> { area.text }.get())
    }

    @Test
    fun `the same typing in a txt editor shows no popup`(robot: FxRobot) {
        val area = open(robot, "plain.txt")

        typeText(robot, area, "[x](")

        // No signal says that nothing comes: a short wait, longer than a source takes to answer.
        WaitForAsyncUtils.sleep(500, TimeUnit.MILLISECONDS)
        assertEquals(emptyList(), completionPopups())
    }
}
