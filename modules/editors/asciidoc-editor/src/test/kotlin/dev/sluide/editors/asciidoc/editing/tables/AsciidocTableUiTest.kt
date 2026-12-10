package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.asciidoc.asciidocEditingParts
import dev.sluide.editors.asciidoc.editing.AsciidocEditingExtension
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.KotlinSampleViewer
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.press
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Menu
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.KeyCode
import javafx.scene.input.PickResult
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The table helpers on a real AsciiDoc code view with the contribution's own parts: one wiring test per connection
 * from Tab, the Table button and the context menu to the table functions (their cases are the pure tests'). Needs a
 * display: key routing, the popup window and the context menu exist only in a scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class AsciidocTableUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 400.0)
        stage.show()
    }

    /** A code view of `guide.adoc` holding [text], extended with the contribution's parts. */
    private fun show(
        robot: FxRobot,
        text: String,
    ): CodeArea {
        val file = dir.resolve("guide.adoc").apply { writeText(text) }
        val extension = AsciidocEditingExtension(asciidocEditingParts(), windows = false, { null }) { null }
        val extensions = CodeEditorExtensions().apply { add { extension.extend(it) } }
        val view = WaitForAsyncUtils.asyncFx<FileView> { KotlinSampleViewer().open(file) }.get()
        val host =
            object : FileViewHost {
                private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

                override fun openFile(file: Path) = false

                override fun openWebPage(uri: URI) {}

                override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
            }
        robot.interact {
            container.children.setAll(view.node)
            view.host = host
        }
        WaitForAsyncUtils.waitForFxEvents()
        return robot.lookup(".code-area").queryAs(CodeArea::class.java)
    }

    private fun FxRobot.select(
        area: CodeArea,
        start: Int,
        end: Int = start,
    ) = interact {
        area.requestFocus()
        area.selectRange(start, end)
    }

    @Test
    fun `Tab in a table selects the next cell's text`(robot: FxRobot) {
        val text = "[cols=\"2*\"]\n|===\n| a\n| bcd\n|===\n"
        val area = show(robot, text)
        robot.select(area, text.indexOf("| a") + 3)

        robot.press(area, KeyCode.TAB)

        assertEquals(text, area.text)
        assertEquals("bcd", area.selectedText)
    }

    @Test
    fun `the Table button opens the size popup and Enter inserts a table at the caret`(robot: FxRobot) {
        val area = show(robot, "intro")
        robot.select(area, 5)

        robot.interact { robot.lookup("#asciidoc-table").queryAs(Button::class.java).fire() }
        robot.press(area, KeyCode.ENTER)

        val table = scanAsciidocTables(area.text).single()
        assertEquals("intro\n\n", area.text.substring(0, table.start))
        assertEquals(true, table.header)
        assertEquals(table.cells.first().textStart, area.caretPosition)
    }

    @Test
    fun `the context menu in a table has the Table submenu that edits it`(robot: FxRobot) {
        val text = "[cols=\"2*\"]\n|===\n| a\n| b\n|===\n"
        val area = show(robot, text)
        val at = text.indexOf("| b") + 2
        // The menu goes by the caret (EditorContextMenu), which a real right click has moved to the click.
        robot.select(area, at)
        val menu = requestMenu(robot, area, at)

        val table = assertNotNull(menu.items.filterIsInstance<Menu>().singleOrNull { it.text == "Table" })
        robot.interact { table.items.single { it.text == "Insert Row Below" }.fire() }

        assertEquals("[cols=\"2*\"]\n|===\n| a\n| b\n\n| \n| \n|===\n", area.text)
    }

    /** The context menu a right click at the character [offset] gives, as the menu event of a real one. */
    private fun requestMenu(
        robot: FxRobot,
        area: CodeArea,
        offset: Int,
    ): ContextMenu {
        robot.interact {
            val bounds = assertNotNull(area.getCharacterBoundsOnScreen(offset, offset + 1).orElse(null))
            val local = area.screenToLocal(bounds.minX + 1, bounds.centerY)
            Event.fireEvent(
                area,
                ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    local.x,
                    local.y,
                    bounds.minX + 1,
                    bounds.centerY,
                    false,
                    PickResult(area, local.x, local.y),
                ),
            )
        }
        return checkNotNull(area.contextMenu)
    }
}
