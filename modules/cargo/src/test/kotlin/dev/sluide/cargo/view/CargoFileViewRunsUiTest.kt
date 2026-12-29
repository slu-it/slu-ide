package dev.sluide.cargo.view

import dev.sluide.cargo.model.PackageAction
import dev.sluide.editors.core.SplitMode
import dev.sluide.editors.core.TextRange
import dev.sluide.editors.core.ViewActivity
import javafx.application.Platform
import javafx.event.Event
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.DialogPane
import javafx.scene.control.ListView
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyEvent
import javafx.scene.layout.Pane
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.io.path.createDirectories
import kotlin.io.path.moveTo
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Runs of the Cargo view: from the tree, its context menus and the toolbar, with the arguments and their history, in
 * the workspace root (ADR 0088, ADR 0089). What each row runs is CargoRunsTest's. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class CargoFileViewRunsUiTest : CargoFileViewUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    private fun loaded(robot: FxRobot): CargoFileView {
        workspace()
        return open(robot).also {
            awaitPackages(robot, it)
            // No run here waits for another, so no question may come.
            it.confirmStop = { _, _ -> error("asked to stop a run") }
        }
    }

    private fun status(view: CargoFileView) = view.runPane.status.text

    private fun awaitRun(
        robot: FxRobot,
        view: CargoFileView,
        line: String,
    ) = eventually(robot) {
        assertTrue(status(view).startsWith("✔ "), status(view))
        assertEquals(line, runLines().lastOrNull())
    }

    @Test
    fun `a double-click on a target runs it in the workspace root with the arguments, the focus stays in the tree`(
        robot: FxRobot,
    ) {
        val view = loaded(robot)
        val root = project.toRealPath()
        robot.interact {
            view.packages.tree.requestFocus()
            view.runPane.arguments.text = "--release 'a b'"
            doubleClick(cell(robot, view, "wsapp"))
        }

        awaitRun(robot, view, "run|-p|wsapp|--bin|wsapp|--release|a b|$root")
        assertTrue(status(view).startsWith("✔ run -p wsapp --bin wsapp — finished in "), status(view))
        assertTrue(taskLog.any { it.endsWith("started: Cargo: run -p wsapp --bin wsapp") }, taskLog.toString())
        robot.interact { assertSame(view.packages.tree, view.node.scene.focusOwner) }
    }

    @Test
    fun `Enter, a row's context menu and the toolbar run, Rerun takes the current arguments`(robot: FxRobot) {
        val view = loaded(robot)
        val root = project.toRealPath()
        val tree = view.packages.tree
        robot.interact {
            tree.root.children[1]
                .isExpanded = true
        }
        robot.interact {
            tree.selectionModel.select(cell(robot, view, "wslib").treeItem)
            Event.fireEvent(tree, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false))
        }
        awaitRun(robot, view, "test|-p|wslib|--lib|$root")

        robot.interact {
            cell(robot, view, "wsapp", target = false)
                .contextMenu.items
                .single { it.text == "Check" }
                .fire()
        }
        awaitRun(robot, view, "check|-p|wsapp|$root")

        // The selected target's package; without a selection the opened manifest's.
        robot.interact { view.actions.getValue(PackageAction.CLIPPY).fire() }
        awaitRun(robot, view, "clippy|-p|wslib|$root")
        robot.interact {
            tree.selectionModel.clearSelection()
            view.actions.getValue(PackageAction.BUILD).fire()
        }
        awaitRun(robot, view, "build|-p|wsapp|$root")

        robot.interact {
            view.runPane.arguments.text = "--quiet"
            view.runPane.rerun.fire()
        }
        awaitRun(robot, view, "build|-p|wsapp|--quiet|$root")
    }

    @Test
    fun `without a selection the toolbar acts on the opened manifest's package, also in a project reached by a link`(
        robot: FxRobot,
    ) {
        linkProject()
        val view = loaded(robot)

        robot.interact {
            view.packages.tree.selectionModel
                .clearSelection()
            assertFalse(view.actions.getValue(PackageAction.BUILD).isDisable, "BUILD is enabled")
            view.actions.getValue(PackageAction.BUILD).fire()
        }

        eventually(
            robot,
        ) { assertTrue(runLines().lastOrNull().orEmpty().startsWith("build|-p|wsapp|"), runLines().toString()) }
    }

    @Test
    fun `the package actions show with the Cargo side and are not focusable`(robot: FxRobot) {
        val view = loaded(robot)
        val buttons = listOf(view.refresh) + view.actions.values

        robot.interact {
            assertEquals(PackageAction.entries.map { it.label }, view.actions.values.map { it.text })
            assertTrue(buttons.all { it.isVisible && !it.isFocusTraversable })
            view.split.mode.set(SplitMode.SOURCE)
            assertTrue(buttons.none { it.isVisible })
        }
    }

    @Test
    fun `started runs' arguments are the manifest's history, an unclosed quote runs nothing`(robot: FxRobot) {
        val view = loaded(robot)
        robot.interact {
            view.runPane.arguments.text = "--release"
            doubleClick(cell(robot, view, "wsapp"))
        }
        eventually(robot) { assertTrue(status(view).startsWith("✔ "), status(view)) }
        val before = runLines().size

        robot.interact {
            view.runPane.arguments.text = "--features 'oops"
            doubleClick(cell(robot, view, "wsapp"))
            assertTrue(status(view).startsWith("✖ Unbalanced"), status(view))
            assertNull(view.runner?.running)
        }
        assertEquals(before, runLines().size)
        val history = robot.from(view.node).lookup(".run-history-list").query<ListView<String>>()
        robot.interact {
            assertEquals(listOf("--release"), histories.entries(view.file, project))
            assertEquals(listOf("--release"), history.items)
        }

        // Moved (the explorer moves the history first), it finds its root again (a workspace of its own now) and shows
        // what is stored for the new path, also an entry another window recorded there.
        val moved = folder.resolve("relocated").createDirectories().resolve("Cargo.toml")
        view.file.moveTo(moved)
        moved.writeText("[package]\n[workspace]\n")
        robot.interact {
            projectData.moved(view.file, moved, project)
            histories.record(moved, project, "--elsewhere")
            assertFalse(view.moved(moved.resolveSibling("cargo.toml")), "a name cargo does not read")
            assertTrue(view.moved(moved))
            assertEquals(listOf("--elsewhere", "--release"), history.items)
        }
        eventually(robot) { assertEquals(folder.resolve("relocated"), view.workspaceRoot) }
    }

    @Test
    fun `a run while another runs asks first, Cancel keeps it, OK stops it, closing warns while one runs`(
        robot: FxRobot,
    ) {
        val view = loaded(robot)
        val asked = mutableListOf<Pair<String, String>>()
        var answer = false
        view.confirmStop = { running, next ->
            asked += running.label to next.label
            answer
        }
        robot.interact {
            view.runPane.arguments.text = "slow"
            doubleClick(cell(robot, view, "wsapp"))
        }
        val slow = slowProcess(robot)
        robot.interact {
            assertEquals(ViewActivity.RUNNING, view.activity.value)
            assertEquals("Cargo.toml is still running run -p wsapp --bin wsapp.", view.closeWarning)
            view.runPane.arguments.text = ""
            view.actions.getValue(PackageAction.CHECK).fire()
        }
        assertEquals(listOf("run -p wsapp --bin wsapp" to "check -p wsapp"), asked)
        robot.interact { assertEquals("run -p wsapp --bin wsapp", view.runner?.running?.label) }
        assertTrue(slow.isAlive, "Cancel keeps the run")

        answer = true
        robot.interact { view.actions.getValue(PackageAction.CHECK).fire() }
        awaitRun(robot, view, "check|-p|wsapp|${project.toRealPath()}")
        eventually(robot) { check(!slow.isAlive) { "the stopped run still runs" } }
    }

    @Test
    fun `the question before stopping a run has Cancel as the default, so Enter keeps the run`(robot: FxRobot) {
        lateinit var alert: Alert
        robot.interact {
            alert =
                stopAlert(
                    "run -p wsapp --bin wsapp is still running. Stop it and run check -p wsapp?",
                    root.scene.window,
                )
            alert.show()
        }
        // Enter fires the default button through the scene's accelerator.
        robot.interact {
            val cancel = alert.dialogPane.lookupButton(ButtonType.CANCEL) as Button
            assertTrue(cancel.isDefaultButton)
            assertFalse((alert.dialogPane.lookupButton(ButtonType.OK) as Button).isDefaultButton)
            assertSame(cancel, alert.dialogPane.scene.focusOwner)
            alert.dialogPane.scene.accelerators
                .getValue(KeyCodeCombination(KeyCode.ENTER))
                .run()
        }
        robot.interact {
            assertEquals(ButtonType.CANCEL, alert.result)
            assertFalse(alert.isShowing)
        }
    }

    @Test
    fun `without a test's answer the stop question is a dialog of the window, Enter keeps the run, OK stops it`(
        robot: FxRobot,
    ) {
        workspace()
        val view = open(robot)
        awaitPackages(robot, view)
        robot.interact {
            view.runPane.arguments.text = "slow"
            doubleClick(cell(robot, view, "wsapp"))
        }
        val slow = slowProcess(robot)
        robot.interact { view.runPane.arguments.text = "" }

        var dialog = askToStop(robot, view)
        robot.interact {
            val stage = dialog.scene.window as Stage
            assertSame(view.node.scene.window, stage.owner)
            assertEquals("Cargo", stage.title)
            assertNull(dialog.headerText)
            assertTrue(
                dialog.contentText.startsWith("run -p wsapp --bin wsapp is still running.") &&
                    dialog.contentText.contains("check -p wsapp"),
                dialog.contentText,
            )
            // Enter fires the default button through the scene's accelerator.
            dialog.scene.accelerators
                .getValue(KeyCodeCombination(KeyCode.ENTER))
                .run()
        }
        eventually(robot) { assertEquals(emptyList(), Window.getWindows().filter { it.scene?.root is DialogPane }) }
        robot.interact { assertEquals("run -p wsapp --bin wsapp", view.runner?.running?.label) }
        assertTrue(slow.isAlive, "Enter keeps the run")

        dialog = askToStop(robot, view)
        robot.interact { (dialog.lookupButton(ButtonType.OK) as Button).fire() }

        awaitRun(robot, view, "check|-p|wsapp|${project.toRealPath()}")
        eventually(robot) { check(!slow.isAlive) { "the stopped run still runs" } }
    }

    /** Fires Check while a run goes and waits for the question. */
    private fun askToStop(
        robot: FxRobot,
        view: CargoFileView,
    ): DialogPane {
        // Not in interact: the question waits for its answer in a nested event loop of the FX thread.
        Platform.runLater { view.actions.getValue(PackageAction.CHECK).fire() }
        lateinit var dialog: DialogPane
        eventually(robot) { dialog = Window.getWindows().mapNotNull { it.scene?.root as? DialogPane }.single() }
        return dialog
    }

    @Test
    fun `once the manifest moved out of the project, Rerun runs in its folder`(robot: FxRobot) {
        val view = loaded(robot)
        robot.interact { doubleClick(cell(robot, view, "wsapp")) }
        awaitRun(robot, view, "run|-p|wsapp|--bin|wsapp|${project.toRealPath()}")
        val outside = support.resolve("elsewhere/Cargo.toml").apply { parent.createDirectories() }
        outside.writeText("[package]\n")

        robot.interact { assertTrue(view.moved(outside)) }
        eventually(robot) {
            assertEquals(
                CargoNote("This Cargo project is outside what the trust check covers."),
                view.packages.shownNote,
            )
        }
        robot.interact { view.runPane.rerun.fire() }

        awaitRun(robot, view, "run|-p|wsapp|--bin|wsapp|${outside.parent.toRealPath()}")
    }

    @Test
    fun `in the workspace's own manifest the actions wait for a selected package`(robot: FxRobot) {
        workspace()
        val view = open(robot, "Cargo.toml")
        awaitPackages(robot, view)

        robot.interact {
            assertTrue(view.actions.values.all { it.isDisable }, "the workspace's manifest has no package")
            view.packages.tree.selectionModel
                .select(
                    view.packages.tree.root.children
                        .last(),
                )
            assertTrue(view.actions.values.none { it.isDisable }, "wslib selected")
            view.packages.tree.selectionModel
                .clearSelection()
            assertTrue(view.actions.values.all { it.isDisable }, "none selected")
        }
    }

    @Test
    fun `a failed run marks the tab until the view is shown again`(robot: FxRobot) {
        val view = loaded(robot)
        robot.interact {
            view.runPane.arguments.text = "fail"
            doubleClick(cell(robot, view, "wsapp"))
        }
        eventually(robot) { assertEquals(ViewActivity.FAILED, view.activity.value) }

        robot.interact {
            view.focus()
            assertEquals(ViewActivity.NONE, view.activity.value)
        }
    }

    @Test
    fun `while only the packages show, focusing focuses the tree and going to a line shows the source beside them`(
        robot: FxRobot,
    ) {
        val view = loaded(robot)
        robot.interact { view.split.mode.set(SplitMode.OTHER) }
        robot.interact {
            view.runPane.arguments.requestFocus()
            view.focusText()
        }
        eventually(robot) { assertSame(view.packages.tree, view.node.scene.focusOwner) }
        robot.interact {
            view.runPane.arguments.requestFocus()
            view.focus()
        }
        eventually(robot) { assertSame(view.packages.tree, view.node.scene.focusOwner) }

        robot.interact { view.showPosition(1, 2) }
        robot.interact { assertEquals(SplitMode.SPLIT, view.split.mode.get()) }
    }

    @ParameterizedTest(name = "from {0} to {1}")
    @CsvSource("OTHER, SPLIT", "SOURCE, SOURCE")
    fun `revealRange shows the source beside the packages and selects there without taking the focus`(
        from: SplitMode,
        expected: SplitMode,
        robot: FxRobot,
    ) {
        val view = loaded(robot)
        val elsewhere = TextField()
        // Hidden with the source alone: then a field outside the view holds the focus.
        val focused = if (from == SplitMode.OTHER) view.packages.tree else elsewhere
        robot.interact {
            view.split.mode.set(from)
            (view.node.scene.root as Pane).children.add(elsewhere)
            focused.requestFocus()
        }

        robot.interact { view.revealRange(TextRange(0, 0, 0, 1)) }

        robot.interact {
            assertEquals(expected, view.split.mode.get())
            assertEquals("[", (view.node.lookup(".code-area") as CodeArea).selectedText)
            assertSame(focused, view.node.scene.focusOwner)
        }
    }

    @Test
    fun `disposing the view ends its run`(robot: FxRobot) {
        val view = loaded(robot)
        robot.interact {
            view.runPane.arguments.text = "slow"
            doubleClick(cell(robot, view, "wsapp"))
        }
        val slow = slowProcess(robot)

        robot.interact { view.dispose() }

        eventually(robot) { check(!slow.isAlive) { "the run of the closed view still runs" } }
        assertTrue(
            taskLog.any {
                it.endsWith("Cargo: run -p wsapp --bin wsapp") && it.contains("finished in")
            },
            taskLog.toString(),
        )
    }

    @Test
    fun `the runs start the chosen cargo only when it is a usable one, else plain cargo`(robot: FxRobot) {
        // CargoViews is built only over this fixture's window services, so its getter is read here, not in a unit test.
        workspace()
        assertEquals(cargo.toString(), views.cargoPath)

        for (unusable in listOf(support.resolve("missing/cargo").toString(), "bin/cargo", support.toString())) {
            settings.apply(unusable)
            assertNull(views.cargoPath, unusable)
        }
        settings.apply("")
        assertNull(views.cargoPath)
    }
}
