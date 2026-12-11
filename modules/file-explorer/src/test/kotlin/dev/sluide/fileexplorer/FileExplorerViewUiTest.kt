package dev.sluide.fileexplorer

import dev.sluide.filewatcher.FileWatcher
import javafx.application.Platform
import javafx.event.Event
import javafx.scene.control.TreeCell
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** Renders the real view in a stage. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FileExplorerViewUiTest : FileExplorerViewUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    @Test
    fun `renders hidden files and folders, folders first`(robot: FxRobot) {
        project.resolve(".hidden-dir").createDirectories()
        project.resolve("sub").createDirectories()
        project.resolve(".hidden-file").createFile()
        project.resolve("visible.txt").createFile()

        robot.interact { view.open(project) }

        assertEquals(
            listOf(project.name, ".hidden-dir", "sub", ".hidden-file", "visible.txt"),
            renderedNames(robot),
        )
    }

    @Test
    fun `expanding a folder renders its children`(robot: FxRobot) {
        project.resolve("sub/deeper").createDirectories()
        project.resolve("sub/inner.txt").createFile()
        robot.interact { view.open(project) }

        robot.interact {
            view.projectNode.children
                .single()
                .isExpanded = true
        }

        assertEquals(listOf(project.name, "sub", "deeper", "inner.txt"), renderedNames(robot))
    }

    @Test
    fun `opening null clears the view`(robot: FxRobot) {
        project.resolve("a.txt").createFile()
        robot.interact { view.open(project) }

        robot.interact { view.open(null) }

        assertNull(view.root)
        assertEquals(emptyList(), renderedNames(robot))
    }

    @Test
    fun `Enter on a selected file requests opening it`(robot: FxRobot) {
        val file = project.resolve("a.txt").createFile()
        val requested = mutableListOf<Path>()
        view.onOpenFile = { requested.add(it) }
        robot.interact { view.open(project) }

        robot.interact {
            view.selectOnly(view.projectNode.children.single())
            pressKey(KeyCode.ENTER)
            view.selectOnly(view.projectNode)
            pressKey(KeyCode.ENTER)
        }

        assertEquals(listOf(file), requested)
    }

    @Test
    fun `double-click on a file requests opening it, on a folder it does not`(robot: FxRobot) {
        val folder = project.resolve("sub").createDirectories()
        val file = project.resolve("a.txt").createFile()
        val requested = mutableListOf<Path>()
        view.onOpenFile = { requested.add(it) }
        robot.interact { view.open(project) }

        val cells = robot.lookup(".tree-cell").queryAllAs(TreeCell::class.java).filter { it.item != null }
        robot.interact {
            doubleClick(cells.single { it.item == file })
            doubleClick(cells.single { it.item == folder })
        }

        assertEquals(listOf(file), requested)
    }

    private fun doubleClick(cell: TreeCell<*>) =
        Event.fireEvent(
            cell,
            MouseEvent(
                MouseEvent.MOUSE_CLICKED,
                1.0,
                1.0,
                1.0,
                1.0,
                MouseButton.PRIMARY,
                2,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                true,
                null,
            ),
        )

    @Test
    fun `files created and deleted on disk appear and disappear`(robot: FxRobot) {
        project.resolve("existing.txt").createFile()
        robot.interact { view.open(project) }

        val created = project.resolve("created.txt").createFile()
        eventually(robot) { assertEquals(listOf(project.name, "created.txt", "existing.txt"), renderedNames(robot)) }

        created.deleteExisting()
        eventually(robot) { assertEquals(listOf(project.name, "existing.txt"), renderedNames(robot)) }
    }

    @Test
    fun `changes inside an expanded subfolder appear and keep the expansion and selection`(robot: FxRobot) {
        val kept = project.resolve("sub/kept.txt").createParentDirectories().createFile()
        robot.interact { view.open(project) }
        robot.interact {
            val sub = view.projectNode.children.single()
            sub.isExpanded = true
            view.selectOnly(sub.children.single())
        }

        // Inserted before the selected file, which moves down a row.
        project.resolve("sub/inner.txt").createFile()
        project.resolve("top.txt").createFile()

        eventually(robot) {
            assertEquals(listOf(project.name, "sub", "inner.txt", "kept.txt", "top.txt"), renderedNames(robot))
        }
        robot.interact { assertEquals(kept, view.selectionModel.selectedItem?.value) }
    }

    @Test
    fun `Refresh in the context menu and F5 re-read loaded folders`(robot: FxRobot) {
        // Without working watches, only a manual refresh can show the new file.
        val unwatched = FileWatcher(Platform::runLater, 50.milliseconds).apply { close() }
        lateinit var manual: FileExplorerView
        robot.interact {
            manual =
                FileExplorerView(unwatched, fontSettings, ExplorerClipboard(), explorerSettings, libraryCodeSettings)
            view.scene.root = manual
            manual.open(project)
        }
        project.resolve("late.txt").createFile()

        val refresh = manual.contextMenu.items.single { it.text == "Refresh" }
        robot.interact { refresh.fire() }
        assertEquals(listOf(project.name, "late.txt"), renderedNames(robot))

        project.resolve("later.txt").createFile()
        robot.interact {
            Event.fireEvent(manual, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F5, false, false, false, false))
        }
        assertEquals(listOf(project.name, "late.txt", "later.txt"), renderedNames(robot))
    }

    @Test
    fun `an entry created while Refresh reads the folders again shows`(robot: FxRobot) {
        project.resolve("data.xyz").createFile()
        robot.interact { view.open(project) }
        // Refresh forgets whether the files can be opened, and the row asks again, between reading the folder and
        // renewing its watch: an entry created then must be read or reported by the new watch.
        var create = false
        view.canOpenFile = {
            if (create) {
                create = false
                project.resolve("later.txt").createFile()
            }
            true
        }
        create = true

        robot.interact { view.refreshAll() }

        eventually(robot) { assertEquals(listOf(project.name, "data.xyz", "later.txt"), renderedNames(robot)) }
    }

    @Test
    fun `Refresh watches a folder again whose watch ended unnoticed`(
        @TempDir outside: Path,
        robot: FxRobot,
    ) {
        // A linked folder outside the project: no watch of the project sees it come back after it was deleted.
        val target = outside.resolve("target")
        target.resolve("a.txt").createParentDirectories().createFile()
        Files.createSymbolicLink(project.resolve("link"), target)
        robot.interact { view.open(project) }
        robot.interact {
            view.projectNode.children
                .single()
                .isExpanded = true
        }
        target.toFile().deleteRecursively()
        eventually(robot) { assertEquals(listOf(project.name, "link"), renderedNames(robot)) }
        target.createDirectories()

        robot.interact { view.refreshAll() }

        target.resolve("later.txt").createFile()
        eventually(robot) { assertEquals(listOf(project.name, "link", "later.txt"), renderedNames(robot)) }
    }

    @Test
    fun `a deleted and recreated subfolder keeps being watched`(robot: FxRobot) {
        val sub = project.resolve("sub").createDirectories()
        robot.interact { view.open(project) }
        robot.interact {
            view.projectNode.children
                .single()
                .isExpanded = true
        }

        sub.toFile().deleteRecursively()
        sub.createDirectories()
        sub.resolve("first.txt").createFile()
        eventually(robot) { assertEquals(listOf(project.name, "sub", "first.txt"), renderedNames(robot)) }

        sub.resolve("second.txt").createFile()
        eventually(robot) {
            assertEquals(listOf(project.name, "sub", "first.txt", "second.txt"), renderedNames(robot))
        }
    }

    @Test
    fun `a compacted row shows its folders, splits when a middle folder gets an entry on disk and joins again`(
        robot: FxRobot,
    ) {
        val app = project.resolve("src/main/kotlin/App.kt").createParentDirectories().createFile()
        project.resolve("README.md").createFile()
        robot.interact {
            explorerSettings.compactFolders.set(true)
            view.open(project)
        }
        robot.interact { view.reveal(app) }
        assertEquals(listOf(project.name, "src/main/kotlin", "App.kt", "README.md"), renderedNames(robot))
        robot.interact {
            assertEquals(
                project.resolve("src/main/kotlin").toString(),
                cellNamed(robot, "src/main/kotlin").tooltip?.text,
            )
        }

        val notes = project.resolve("src/main/notes.txt").createFile()

        eventually(robot) {
            assertEquals(
                listOf(project.name, "src/main", "kotlin", "App.kt", "notes.txt", "README.md"),
                renderedNames(robot),
            )
            assertEquals(app, view.selectionModel.selectedItem?.value)
        }

        notes.deleteExisting()

        eventually(robot) {
            assertEquals(listOf(project.name, "src/main/kotlin", "App.kt", "README.md"), renderedNames(robot))
            assertEquals(app, view.selectionModel.selectedItem?.value)
        }
    }

    @Test
    fun `turning the setting off shows the generated folders and turning it on hides them again`(robot: FxRobot) {
        project.resolve("package.json").createFile()
        val inside = project.resolve("node_modules/a.js").createParentDirectories().createFile()
        robot.interact { view.open(project) }
        assertEquals(listOf(project.name, "package.json"), renderedNames(robot))

        robot.interact { explorerSettings.hideGeneratedFolders.set(false) }
        assertEquals(listOf(project.name, "node_modules", "package.json"), renderedNames(robot))

        robot.interact { explorerSettings.hideGeneratedFolders.set(true) }
        assertEquals(listOf(project.name, "package.json"), renderedNames(robot))

        // A selected row that goes with the folder is replaced by the nearest ancestor still shown.
        robot.interact { explorerSettings.hideGeneratedFolders.set(false) }
        robot.interact { view.reveal(inside) }
        robot.interact { assertEquals(inside, view.selectionModel.selectedItem?.value) }
        robot.interact { explorerSettings.hideGeneratedFolders.set(true) }
        assertEquals(listOf(project.name, "package.json"), renderedNames(robot))
        robot.interact { assertEquals(project, view.selectionModel.selectedItem?.value) }
    }

    @Test
    fun `Collapse All hides a revealed generated folder again and selects the project`(robot: FxRobot) {
        revealedGeneratedFolderIsHiddenAgainBy(robot) { view.collapseAll() }
    }

    @Test
    fun `Refresh hides a revealed generated folder again and selects the project`(robot: FxRobot) {
        revealedGeneratedFolderIsHiddenAgainBy(robot) { view.refreshAll() }
    }

    private fun revealedGeneratedFolderIsHiddenAgainBy(
        robot: FxRobot,
        action: () -> Unit,
    ) {
        project.resolve("package.json").createFile()
        val file = project.resolve("node_modules/x/index.js").createParentDirectories().createFile()
        robot.interact { view.open(project) }
        robot.interact { view.reveal(file) }
        robot.interact { assertEquals(file, view.selectionModel.selectedItem?.value) }

        robot.interact { action() }

        assertEquals(listOf(project.name, "package.json"), renderedNames(robot))
        robot.interact { assertEquals(project, view.selectionModel.selectedItem?.value) }
    }

    @Test
    fun `revealing a file in a hidden generated folder shows the folder and selects the file`(robot: FxRobot) {
        project.resolve("package.json").createFile()
        val file = project.resolve("node_modules/x/index.js").createParentDirectories().createFile()
        robot.interact { view.open(project) }

        robot.interact { assertTrue(view.reveal(file)) }

        robot.interact { assertEquals(file, view.selectionModel.selectedItem?.value) }
        assertEquals(
            listOf(project.name, "node_modules", "x", "index.js", "package.json"),
            renderedNames(robot),
        )
    }
}
