package dev.sluide.fileexplorer

import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.Labeled
import javafx.scene.control.MenuItem
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.KeyCode
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color
import javafx.scene.paint.Paint
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignP
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createParentDirectories
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The folder and file actions the window adds to the explorer's context menu. Needs a display, see the `uiTest` task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FileExplorerViewFolderActionsUiTest : FileExplorerViewUiFixture() {
    private val ranOn = mutableListOf<Path>()

    // Nested, as in the main window: the menu sees the view's stylesheets only when the view is the scene's root.
    @Start
    fun start(stage: Stage) = startView(stage, wrap = { StackPane(it) })

    private fun menuTexts(
        robot: FxRobot,
        node: Node,
        keyboard: Boolean = false,
    ): List<String?> {
        robot.interact {
            Event.fireEvent(
                node,
                ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1.0, 1.0, 1.0, 1.0, keyboard, null),
            )
        }
        val texts = view.contextMenu.items.map { it.text }
        robot.interact { view.contextMenu.hide() }
        return texts
    }

    private fun actionItem(
        robot: FxRobot,
        node: Node,
        label: String,
        keyboard: Boolean = false,
    ): MenuItem {
        menuTexts(robot, node, keyboard)
        return view.contextMenu.items.single { it.text == label }
    }

    private fun fireAction(
        robot: FxRobot,
        node: Node,
    ) {
        val item = actionItem(robot, node, "Do it")
        robot.interact { item.fire() }
    }

    private fun action(
        label: String = "Do it",
        result: (Path) -> FolderActionResult,
    ) = FolderAction(label) {
        ranOn.add(it)
        result(it)
    }

    private fun openProject(robot: FxRobot) {
        project.resolve("sub/inner.txt").createParentDirectories().createFile()
        robot.interact { view.open(project) }
    }

    @Test
    fun `the items follow New Folder, also when the actions are set after the menu was built`(robot: FxRobot) {
        openProject(robot)
        assertEquals(false, menuTexts(robot, view).contains("Do it"))

        view.folderActions =
            listOf(action("First") { FolderActionResult(null) }, action("Second") { FolderActionResult(null) })
        val texts = menuTexts(robot, view)
        val newFolder = texts.indexOf("New Folder…")
        assertEquals(listOf("First", "Second"), texts.subList(newFolder + 1, newFolder + 3))
        assertEquals(null, texts[newFolder + 3], "a separator follows")

        // Showing the menu again does not duplicate them.
        assertEquals(texts, menuTexts(robot, view))
    }

    @Test
    fun `the action runs on the clicked folder or the opened folder, and is disabled on a file`(robot: FxRobot) {
        openProject(robot)
        robot.interact {
            view.projectNode.children
                .single()
                .isExpanded = true
        }
        view.folderActions = listOf(action { FolderActionResult(null) })

        fireAction(robot, cellNamed(robot, "sub"))
        assertTrue(actionItem(robot, cellNamed(robot, "inner.txt"), "Do it").isDisable)
        assertFalse(actionItem(robot, view, "Do it").isDisable, "enabled for the empty area")
        fireAction(robot, view)

        assertEquals(listOf(project.resolve("sub"), project), ranOn)
        // Several entries are no folder.
        robot.interact {
            view.selectionModel.clearSelection()
            view.selectionModel.select(view.projectNode.children.single())
            view.selectionModel.select(
                view.projectNode.children
                    .single()
                    .children
                    .single(),
            )
        }
        assertTrue(actionItem(robot, view, "Do it", keyboard = true).isDisable)
    }

    @Test
    fun `an action with appliesTo is listed only on the folder it applies to and runs on it`(robot: FxRobot) {
        project.resolve("other").createDirectories()
        openProject(robot)
        robot.interact {
            view.projectNode.children.forEach { it.isExpanded = true }
        }
        view.folderActions =
            listOf(
                FolderAction("Only sub", appliesTo = { it.name == "sub" }) {
                    ranOn.add(it)
                    FolderActionResult(null)
                },
            )

        assertFalse("Only sub" in menuTexts(robot, cellNamed(robot, "other")))
        assertFalse("Only sub" in menuTexts(robot, cellNamed(robot, "inner.txt")))
        assertFalse("Only sub" in menuTexts(robot, view), "the project folder does not apply")
        val item = actionItem(robot, cellNamed(robot, "sub"), "Only sub")
        assertFalse(item.isDisable)
        robot.interact { item.fire() }
        assertEquals(listOf(project.resolve("sub")), ranOn)
    }

    @Test
    fun `the empty area lists an appliesTo action for the project folder, enabled`(robot: FxRobot) {
        openProject(robot)
        view.folderActions =
            listOf(
                FolderAction("Only project", appliesTo = { it == project }) {
                    ranOn.add(it)
                    FolderActionResult.NONE
                },
                FolderAction("Other", appliesTo = { it != project }) { FolderActionResult.NONE },
            )

        val texts = menuTexts(robot, view)
        assertTrue("Only project" in texts)
        assertFalse("Other" in texts)
        val item = actionItem(robot, view, "Only project")
        assertFalse(item.isDisable)
        robot.interact { item.fire() }
        assertEquals(listOf(project), ranOn)
    }

    @Test
    fun `without a project the empty area lists no appliesTo action and disables the others`(robot: FxRobot) {
        view.folderActions =
            listOf(
                FolderAction("Everywhere") { FolderActionResult.NONE },
                FolderAction("Somewhere", appliesTo = { true }) { FolderActionResult.NONE },
            )

        assertFalse("Somewhere" in menuTexts(robot, view))
        assertTrue(actionItem(robot, view, "Everywhere").isDisable)
    }

    @Test
    fun `an appliesTo action follows the row's folder flag, as New Folder does, not the disk`(robot: FxRobot) {
        openProject(robot)
        view.folderActions =
            listOf(FolderAction("Only sub", appliesTo = { it.name == "sub" }) { FolderActionResult.NONE })
        val cell = cellNamed(robot, "sub")
        var texts = emptyList<String?>()
        var newFolderDisabled = true
        robot.interact {
            // In one FX turn: the watcher's refresh of the removed folder runs after it, so the row is still a folder.
            project.resolve("sub").toFile().deleteRecursively()
            Event.fireEvent(
                cell,
                ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1.0, 1.0, 1.0, 1.0, false, null),
            )
            texts = view.contextMenu.items.map { it.text }
            newFolderDisabled =
                view.contextMenu.items
                    .single { it.text == "New Folder…" }
                    .isDisable
            view.contextMenu.hide()
        }

        assertFalse(newFolderDisabled)
        assertTrue("Only sub" in texts)
    }

    @Test
    fun `Find in Folder is offered for one folder only when the hook is set and gives it the folder`(robot: FxRobot) {
        openProject(robot)
        robot.interact {
            view.projectNode.children
                .single()
                .isExpanded = true
        }
        assertFalse(actionItem(robot, cellNamed(robot, "sub"), "Find in Folder…").isVisible)
        val found = mutableListOf<Path>()
        view.findInFolder = { found.add(it) }

        val item = actionItem(robot, cellNamed(robot, "sub"), "Find in Folder…")
        assertTrue(item.isVisible)
        assertEquals(FIND_IN_FOLDER_KEYS.displayText, item.accelerator.displayText)
        robot.interact { item.fire() }
        assertEquals(listOf(project.resolve("sub")), found)

        // The key stays with the window's accelerator: the explorer neither takes it nor runs the hook.
        var reached = 0
        robot.interact {
            view.selectionModel.clearAndSelect(view.getRow(view.projectNode.children.single()))
            // A real accelerator would sit in the scene (JavaFX installs the menu's); the shown-only one does not.
            assertFalse(view.scene.accelerators.containsKey(FIND_IN_FOLDER_KEYS))
            view.scene.accelerators[FIND_IN_FOLDER_KEYS] = Runnable { reached++ }
            pressKey(KeyCode.F, shortcut = true, shift = true)
            view.scene.accelerators.remove(FIND_IN_FOLDER_KEYS)
        }
        assertEquals(1, reached)
        assertEquals(1, found.size)

        assertFalse(actionItem(robot, cellNamed(robot, "inner.txt"), "Find in Folder…").isVisible)
        assertFalse(actionItem(robot, view, "Find in Folder…").isVisible, "the empty area is no folder")
    }

    @Test
    fun `a file action follows Open for a single file it applies to and runs on that file`(robot: FxRobot) {
        project.resolve("run.txt").createFile()
        project.resolve("readme.md").createFile()
        openProject(robot)
        val performed = mutableListOf<Path>()
        view.fileActions =
            listOf(FileAction("Run", { Region() }, { it.name.endsWith(".txt") }) { performed.add(it) })

        val texts = menuTexts(robot, cellNamed(robot, "run.txt"))
        assertEquals("Run", texts[texts.indexOf("Open") + 1])
        assertFalse("Run" in menuTexts(robot, cellNamed(robot, "readme.md")), "gone for a file it does not apply to")

        val run = actionItem(robot, cellNamed(robot, "run.txt"), "Run")
        assertNotNull(run.graphic)
        robot.interact { run.fire() }
        assertEquals(listOf(project.resolve("run.txt")), performed)
    }

    @ParameterizedTest(name = "dark = {0}")
    @ValueSource(booleans = [false, true])
    fun `the icon of a file action has the colour of the menu's text, also focused`(
        dark: Boolean,
        robot: FxRobot,
    ) {
        project.resolve("run.txt").createFile()
        openProject(robot)
        view.fileActions = listOf(FileAction("Run", { FontIcon(MaterialDesignP.PLAY) }, { true }) {})
        // Dark like the dark theme, which re-tints Modena's colours: an icon left black would vanish.
        val darkCss = "data:text/css,.root { -fx-base: %233c3f41; -fx-background: %232b2b2b; }"
        if (dark) robot.interact { view.scene.stylesheets += darkCss }

        robot.interact {
            val cell = cellNamed(robot, "run.txt")
            Event.fireEvent(
                cell,
                ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1.0, 1.0, 1.0, 1.0, false, null),
            )
        }
        val icon = {
            view.contextMenu.items
                .single { it.text == "Run" }
                .graphic as FontIcon
        }
        val label = { robot.lookup(".context-menu .label").queryAll<Labeled>().first { it.text == "Run" } }
        robot.interact {
            assertEquals(label().textFill, icon().iconColor)
            // The glyph font stays (a replaced inline style showed an empty box in the label's font).
            assertNotEquals(label().font.family, icon().font.family)
            if (dark) assertNotEquals<Paint>(Color.BLACK, icon().iconColor)
            label().parent.requestFocus()
        }
        robot.interact {
            assertTrue(label().parent.isFocused)
            assertEquals(label().textFill, icon().iconColor, "on the focused item")
            view.contextMenu.hide()
        }
    }
}
