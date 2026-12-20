package dev.sluide.ide

import dev.sluide.rusttests.RunnableKind
import dev.sluide.rusttests.RustRunnable
import dev.sluide.testruns.SourceSide
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.DialogPane
import javafx.scene.control.Label
import javafx.scene.input.ContextMenuEvent
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * UI tests of the terminal tabs a binary's Run reuses by name (ADR 0217), started as the editor's ▶ does: through the
 * window's Rust test launcher, whose terminal launches ask the Tests tab's unsaved question
 * (`TestRuns.askToSaveUnder`), then go to `CargoViews.runInTerminal`. A stand-in `cargo` script
 * is the command; rewriting it changes what the next run does. Needs a display, see the `uiTest` task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowReusedTerminalsUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** Reads [read] on the FX thread, where the controls may be read; not from inside `eventually`. */
    private fun <T> onFx(read: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { read() }).get()

    private fun binaryRunnable(file: Path) =
        RustRunnable(
            RunnableKind.BINARY,
            "demo",
            0,
            0..2,
            false,
            listOf("run", "--bin", "demo"),
            emptyList(),
            file.parent,
        )

    /** The terminal tabs of the binary's run; on the FX thread. */
    private fun runTabs() = editorArea.tabs.filter { it.title.value.startsWith("Run demo") }

    @Test
    fun `a binary's run reuses its terminal tab by name, asking while it runs and replacing it once it ended`(
        robot: FxRobot,
    ) {
        // The launcher's Terminal result goes through CargoViews.runInTerminal, which the window sets to the reusing one.
        val owners = mutableListOf<Any?>()
        var stop = false
        mainWindow.tools.confirmStop = { owner, name ->
            owners += owner
            assertEquals("Run demo", name)
            stop
        }
        robot.interact { projectService.open(project) }

        fun launch() = launch(robot)

        // A binary that keeps running.
        standInCargo("exec sleep 60")
        launch()
        eventually(robot) { assertEquals(1, runTabs().size) }
        val first = onFx { runTabs().single() }
        launch()
        eventually(robot) { assertEquals(1, owners.size) }
        assertSame(stage, owners.single(), "the window owns the question")
        assertSame(first, onFx { runTabs().single() }, "No keeps the running tab")

        // Stop and Run replaces it by one whose command ends at once.
        stop = true
        standInCargo("exit 3")
        launch()
        eventually(robot) { assertEquals(2, owners.size) }
        eventually(robot) { assertFalse(first === runTabs().singleOrNull()) }
        val second = onFx { runTabs().single() }
        eventually(robot) { assertTrue(terminals.hasEnded(second)) }

        // An ended one is replaced without a question.
        launch()
        eventually(robot) { assertFalse(second === runTabs().singleOrNull()) }
        assertEquals(2, owners.size, "no question for an ended tab")
        assertEquals(1, onFx { runTabs().size })
        assertEquals(false, onFx { editorArea.isOnRight(runTabs().single()) }, "the left side stays the left side")
        assertEquals(1, onFx { terminals.openCount })
    }

    private val main: Path
        get() =
            project.resolve("src/main.rs").apply {
                parent.createDirectories()
                writeText("fn main() {}\n")
            }

    private fun launch(robot: FxRobot) {
        robot.interact { launchersOfWindows.single().launch(main, binaryRunnable(main), SourceSide.LEFT) }
    }

    /** Moves the "Run demo" tab to the right side with its context menu, as a user does. */
    private fun moveToRight(robot: FxRobot) {
        val header =
            robot
                .lookup(".editor-tab")
                .queryAll<Node>()
                .first { node -> node.lookupAll(".label").any { (it as Label).text.startsWith("Run demo") } }
        robot.interact {
            val bounds = header.localToScreen(header.boundsInLocal)
            Event.fireEvent(
                header,
                ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    header.boundsInLocal.centerX,
                    header.boundsInLocal.centerY,
                    bounds.centerX,
                    bounds.centerY,
                    false,
                    null,
                ),
            )
            val menu = Window.getWindows().filterIsInstance<ContextMenu>().first { it.isShowing }
            menu.items.single { it.text == "Move to Right Side" }.fire()
            menu.hide()
        }
    }

    @Test
    fun `a tab the user closed is not reused, and an ended one comes back on the side it was on`(robot: FxRobot) {
        val owners = mutableListOf<Any?>()
        mainWindow.tools.confirmStop = { owner, _ ->
            owners += owner
            true
        }
        robot.interact {
            projectService.open(project)
            editorArea.open(main)
        }
        standInCargo("exit 3")
        launch(robot)
        eventually(robot) { assertTrue(runTabs().size == 1 && terminals.hasEnded(runTabs().single())) }
        val first = onFx { runTabs().single() }
        robot.interact { editorArea.close(first) }

        launch(robot)

        eventually(robot) { assertEquals(1, runTabs().size) }
        val second = onFx { runTabs().single() }
        assertFalse(first === second)
        assertEquals(emptyList(), owners, "a closed tab is not asked about")
        eventually(robot) { assertTrue(terminals.hasEnded(second)) }
        // With a file open on the left, an ended tab on the left is replaced there.
        launch(robot)
        eventually(robot) { assertFalse(second === runTabs().singleOrNull()) }
        assertEquals(false, onFx { editorArea.isOnRight(runTabs().single()) })
        val third = onFx { runTabs().single() }
        eventually(robot) { assertTrue(terminals.hasEnded(third)) }
        moveToRight(robot)
        assertEquals(true, onFx { editorArea.isOnRight(third) })

        launch(robot)

        eventually(robot) { assertFalse(third === runTabs().singleOrNull()) }
        assertEquals(true, onFx { editorArea.isOnRight(runTabs().single()) }, "the new run is on the same side")
        assertEquals(emptyList(), owners)
    }

    /** Presses [label] in the question the window shows (a nested event loop: not from inside `interact`). */
    private fun answer(
        robot: FxRobot,
        label: String,
    ) {
        val pane = question()
        robot.interact {
            pane.buttonTypes
                .map { pane.lookupButton(it) as Button }
                .single { it.text == label }
                .fire()
        }
    }

    /** The question the window shows, waited for up to 20 s. */
    private fun question(): DialogPane {
        val deadline = System.nanoTime() + 20_000_000_000L
        var pane: DialogPane? = null
        while (pane == null) {
            if (System.nanoTime() > deadline) fail("no question")
            WaitForAsyncUtils.waitForFxEvents()
            pane =
                onFx {
                    Window
                        .getWindows()
                        .mapNotNull {
                            it.scene?.root as? DialogPane
                        }.firstOrNull { it.scene.window.isShowing }
                }
        }
        return pane
    }

    @Test
    fun `a binary's run asks about its unsaved files first, and Cancel runs nothing`(robot: FxRobot) {
        val file = main
        standInCargo("exit 0")
        robot.interact {
            projectService.open(project)
            editorArea.open(file)
        }
        robot.interact { shownArea(robot).appendText("// edited\n") }

        robot.interact { launchersOfWindows.single().launch(file, binaryRunnable(file), SourceSide.LEFT) }
        val pane = question()

        assertEquals("main.rs has unsaved changes.", onFx { pane.contentText })
        assertEquals(
            listOf("Save and Run", "Run Saved Version", "Cancel"),
            onFx { pane.buttonTypes.map { (pane.lookupButton(it) as Button).text } },
        )
        answer(robot, "Cancel")
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(emptyList(), onFx { runTabs() }, "nothing runs")
        assertEquals(0, onFx { terminals.openCount })
    }

    @Test
    fun `the window's own question about a running tab keeps it on Cancel and replaces it on Stop and Run`(
        robot: FxRobot,
    ) {
        robot.interact { projectService.open(project) }
        standInCargo("exec sleep 60")
        launch(robot)
        eventually(robot) { assertEquals(1, runTabs().size) }
        val first = onFx { runTabs().single() }

        launch(robot)
        answer(robot, "Cancel")

        eventually(robot) { assertSame(first, runTabs().single()) }
        launch(robot)
        answer(robot, "Stop and Run")
        eventually(robot) { assertFalse(first === runTabs().singleOrNull()) }
        assertEquals(1, onFx { terminals.openCount })
    }
}
