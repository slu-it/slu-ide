package dev.sluide.ide

import dev.sluide.dockersandbox.SessionChoice
import dev.sluide.dockersandbox.SessionPicker
import dev.sluide.gitlog.CommitExplainRequest
import dev.sluide.gitlog.ExplainCommit
import javafx.application.Platform
import javafx.scene.control.Menu
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** UI tests of the main window's Docker Sandbox menu. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowSandboxUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    private fun sessionItem(robot: FxRobot) = sandboxItems(robot)[0]

    private fun consoleItem(robot: FxRobot) = sandboxItems(robot)[1]

    @Test
    fun `offers the session item with an accelerator, disabled without a folder, and named by the folder`(
        robot: FxRobot,
    ) {
        val item = sessionItem(robot)

        assertEquals("New Session (Claude Code)", item.text)
        assertEquals(
            KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN),
            item.accelerator,
        )
        assertTrue(item.isDisable)

        val folder = home.resolve("work/project").createDirectories()
        robot.interact { projectService.open(folder) }
        assertEquals("New Session (Claude Code)", item.text)
        assertFalse(item.isDisable)

        folder.resolve("sbxenv.yaml").createFile()
        robot.interact { menu(robot, "Docker Sandbox").onShowing.handle(null) }

        assertEquals("New Session (Environment)", item.text)
        assertFalse(item.isDisable)
    }

    @Test
    fun `offers the Management Console second, without an accelerator and enabled without a folder`(robot: FxRobot) {
        val item = consoleItem(robot)

        assertEquals(2, sandboxItems(robot).size)
        assertEquals("Management Console", item.text)
        assertNull(item.accelerator)
        assertFalse(item.isDisable)
        assertTrue(sessionItem(robot).isDisable, "the session item still needs a folder")
    }

    @Test
    fun `firing the sandbox item chooses the action again from the current folder`(robot: FxRobot) {
        val folder = home.resolve("work/project").createDirectories()
        val file = folder.resolve("sbxenv.yaml").createFile()
        robot.interact { projectService.open(folder) }
        robot.interact { menu(robot, "Docker Sandbox").onShowing.handle(null) }
        assertEquals("New Session (Environment)", sessionItem(robot).text)

        // The menu is not shown again, so its label is stale when the accelerator fires.
        file.deleteExisting()
        robot.interact { sessionItem(robot).fire() }

        // The fake shell may already have exited, which appends " (exited)" to the title.
        assertTrue(tabTitles(robot).single().startsWith("Docker Sandbox 1"), tabTitles(robot).toString())
    }

    @Test
    fun `starting a sandbox where it may not run shows an error and opens no tab`(robot: FxRobot) {
        val errors = mutableListOf<String>()
        mainWindow.showError = { _, message -> errors += message }
        robot.interact { projectService.open(home) }

        // Fired directly: the menu would not offer it, the start is checked again.
        robot.interact { sessionItem(robot).fire() }

        assertEquals(1, errors.size)
        assertTrue(errors.single().startsWith("Claude Code cannot be started. Docker sandboxes run only"), errors[0])
        assertEquals(emptyList(), tabTitles(robot))
        assertEquals(0, terminals.openCount)
    }

    @Test
    fun `the Docker Sandbox menu and its items are disabled without sbx, and until sbx has been found`(robot: FxRobot) {
        assertFalse(menu(robot, "Docker Sandbox").isDisable)

        val missing = otherWindowSandboxMenu(robot, CompletableFuture.completedFuture(false))
        WaitForAsyncUtils.waitForFxEvents()
        assertTrue(missing.isDisable)
        assertTrue(missing.items.all { it.isDisable })

        val sbxInstalled = CompletableFuture<Boolean>()
        val menu = otherWindowSandboxMenu(robot, sbxInstalled)
        WaitForAsyncUtils.waitForFxEvents()
        assertTrue(menu.isDisable)
        assertTrue(menu.items.all { it.isDisable })
        val gitLogAsk = assertNotNull(onFx { gitLogViews.last().askClaude })
        assertFalse(onFx { gitLogAsk.available() }, "the git log's Ask Claude waits for sbx too")

        sbxInstalled.complete(true)
        WaitForAsyncUtils.waitForFxEvents()

        assertFalse(menu.isDisable)
        assertTrue(menu.items.none { it.isDisable })
        assertTrue(onFx { gitLogAsk.available() })
    }

    @Test
    fun `the Management Console keeps one SBX tab, selects it while running, reopens once closed, replaces once ended`(
        robot: FxRobot,
    ) {
        // A stub sbx that runs until the file "stop" exists and then exits with the code in it, found through the
        // .profile of the test home folder.
        val bin = home.resolve("bin").createDirectories()
        val stop = home.resolve("stop")
        bin.resolve("sbx").apply {
            writeText("#!/bin/sh\nwhile [ ! -e '$stop' ]; do sleep 0.1; done\nexit \$(cat '$stop')\n")
            toFile().setExecutable(true)
        }
        home.resolve(".profile").writeText("PATH=\"$bin:\$PATH\"\nexport PATH\n")
        shellEnvironment += mapOf("HOME" to home.toString(), "SHELL" to "/bin/sh")

        // The stub's exit changes tabs and titles on the FX thread, so everything is read there.
        fun <T> onFx(read: () -> T): T {
            var value: T? = null
            robot.interact { value = read() }
            @Suppress("UNCHECKED_CAST")
            return value as T
        }

        robot.interact { consoleItem(robot).fire() }
        val console = checkNotNull(onFx { editorArea.selectedTab })
        assertEquals(listOf("SBX"), onFx { editorArea.tabs.map { it.title.value } })
        assertTrue(console.tooltip.endsWith("$home: sbx"), console.tooltip)

        robot.interact { menu(robot, "Terminal").items.single().fire() }
        assertNotSame(console, onFx { editorArea.selectedTab })
        robot.interact { consoleItem(robot).fire() }

        assertEquals(2, onFx { editorArea.tabs.size })
        assertSame(console, onFx { editorArea.selectedTab })

        // Closed by the user while it runs: the item opens a new one instead of selecting the closed tab.
        robot.interact { editorArea.close(console) }
        robot.interact { consoleItem(robot).fire() }

        val second = checkNotNull(onFx { editorArea.selectedTab })
        assertNotSame(console, second)
        assertEquals("SBX", onFx { second.title.value })
        assertEquals(2, onFx { editorArea.tabs.size })

        stop.writeText("1")
        eventually(robot) { assertTrue(terminals.hasEnded(second)) }
        robot.interact { consoleItem(robot).fire() }

        val fresh = checkNotNull(onFx { editorArea.selectedTab })
        assertNotSame(second, fresh)
        assertEquals(1, onFx { editorArea.tabs.count { it.title.value.startsWith("SBX") } })
        assertEquals(2, onFx { editorArea.tabs.size })
        assertFalse(onFx { editorArea.tabs.contains(second) })

        eventually(robot) { assertTrue(terminals.hasEnded(fresh)) }

        // Exiting with 0 closes the tab: it leaves the editor area and the item opens a new one.
        stop.deleteExisting()
        robot.interact { consoleItem(robot).fire() }
        val running = checkNotNull(onFx { editorArea.selectedTab })
        assertNotSame(fresh, running)
        stop.writeText("0")
        eventually(robot) { assertFalse(onFx { editorArea.tabs.contains(running) }) }
        assertEquals(0, onFx { editorArea.tabs.count { it.title.value.startsWith("SBX") } })

        stop.deleteExisting()
        robot.interact { consoleItem(robot).fire() }
        assertEquals(1, onFx { editorArea.tabs.count { it.title.value.startsWith("SBX") } })
    }

    /** What the replaced chooser was asked, and what it answers; a real dialog would block the FX thread. */
    private val picks = mutableListOf<List<String>>()
    private var pickAnswer: SessionChoice? = null

    /** The window's own chooser, replaced by the recorder in [askClaudeMenu]. */
    private var realPicker: SessionPicker? = null

    /** Reads [read] on the FX thread, where the controls may be read. */
    private fun <T> onFx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T> { read() }.get()

    /**
     * Opens `notes.txt` of the project [folder] and returns the "Ask Claude" submenu of its context menu. The chooser
     * and the error dialog are replaced by recorders first, as a real modal dialog would hang a broken path.
     */
    private fun askClaudeMenu(
        robot: FxRobot,
        errors: MutableList<String> = mutableListOf(),
        folder: Path = home.resolve("work/project"),
    ): Menu {
        mainWindow.showError = { _, message -> errors += message }
        realPicker = mainWindow.tools.askClaude.sessionPicker
        mainWindow.tools.askClaude.sessionPicker =
            SessionPicker { sessions, _, _, _ ->
                picks += sessions
                pickAnswer
            }
        folder.createDirectories()
        val file = folder.resolve("notes.txt").apply { writeText("hello world\n") }
        robot.interact { projectService.open(folder) }
        robot.interact { editorArea.open(file) }
        eventually(robot) { assertEquals(1, robot.lookup(".code-area").queryAllAs(CodeArea::class.java).size) }
        return onFx {
            val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
            val menu = checkNotNull(area.contextMenu)
            val at = area.localToScreen(5.0, 5.0)
            menu.show(area, at.x, at.y)
            menu.items
                .filterIsInstance<Menu>()
                .single { it.text == "Ask Claude" }
                .also { menu.hide() }
        }
    }

    /** A stub `sbx` that runs until the file `stop` exists, so session tabs stay running; found by the login shell. */
    private fun runningSandboxes() {
        val bin = home.resolve("bin").createDirectories()
        bin.resolve("sbx").apply {
            writeText("#!/bin/sh\nwhile [ ! -e '${home.resolve("stop")}' ]; do sleep 0.1; done\n")
            toFile().setExecutable(true)
        }
        home.resolve(".profile").writeText("PATH=\"$bin:\$PATH\"\nexport PATH\n")
        shellEnvironment += mapOf("HOME" to home.toString(), "SHELL" to "/bin/sh")
    }

    @Test
    fun `an editor's context menu offers Ask Claude with Explain File once sbx is found`(robot: FxRobot) {
        val menu = askClaudeMenu(robot)

        assertEquals(listOf("Explain File"), onFx { menu.items.map { it.text } })
        assertFalse(onFx { menu.items.single().isDisable })
    }

    @Test
    fun `the git log's Ask Claude asks the window's sessions about the project's repository`(robot: FxRobot) {
        val errors = mutableListOf<String>()
        mainWindow.showError = { _, message -> errors += message }
        val folder = home.resolve("work/project").createDirectories()
        folder.resolve(".git").createDirectories()
        robot.interact { projectService.open(folder) }
        val ask = assertNotNull(onFx { gitLogView.askClaude }, "the git log has no Ask Claude")
        val commits = listOf(ExplainCommit("a1", "First", false))
        val inside = CommitExplainRequest(folder, commits)

        eventually(robot) { assertTrue(onFx { ask.available() }) }
        assertEquals("repository outside the project folder", onFx { ask.problem(inside.copy(root = home)) })
        assertNull(onFx { ask.problem(inside) })
        robot.interact { ask.explain(inside) }

        assertEquals(emptyList(), errors)
        assertEquals(1, terminals.openCount)
    }

    @Test
    fun `Explain File without a running session starts one and selects its tab`(robot: FxRobot) {
        val errors = mutableListOf<String>()
        val item = askClaudeMenu(robot, errors).items.single()

        robot.interact { item.fire() }

        assertEquals(emptyList(), errors)
        assertEquals(1, terminals.openCount)
        assertEquals(emptyList(), picks, "nothing to choose from")
        val selected = onFx { editorArea.selectedTab!!.title.value }
        assertTrue(selected.startsWith("Docker Sandbox 1"), selected)
    }

    @Test
    fun `where no session may start the item says why and firing it shows the error in the window`(robot: FxRobot) {
        val errors = mutableListOf<String>()
        // The project folder is the home folder: sandboxes run only below it.
        val menu = askClaudeMenu(robot, errors, folder = home)
        val item = menu.items.single()
        assertTrue(onFx { item.text.startsWith("Explain File (Docker sandboxes run only") }, onFx { item.text })
        assertTrue(onFx { item.isDisable })

        // Fired directly: the menu would not offer it, the start is checked again.
        robot.interact { item.fire() }

        assertEquals(1, errors.size)
        assertTrue(errors.single().startsWith("Claude Code cannot be started. Docker sandboxes run only"), errors[0])
        assertEquals(emptyList(), tabTitles(robot).filter { it.startsWith("Claude Code") })
    }

    @Test
    fun `with a running session the chooser is asked and the chosen tab is selected`(robot: FxRobot) {
        runningSandboxes()
        val item = askClaudeMenu(robot).items.single()
        robot.interact { item.fire() }
        // The stub sbx never shows Claude Code's input box, so the prompt waits, in a row of the window's tasks.
        eventually(robot) {
            assertEquals(
                listOf("Waiting for Docker Sandbox 1"),
                onFx { backgroundTasks.first().shown.map { it.name.value } },
            )
        }
        val notes = onFx { editorArea.tabs.first() }
        val session = onFx { editorArea.tabs.single { it.title.value.startsWith("Docker Sandbox 1") } }
        // Another tab is selected first, so that selecting the session is what the choice did.
        robot.interact { editorArea.select(notes) }
        assertSame(notes, onFx { editorArea.selectedTab })
        pickAnswer = SessionChoice.Existing(0)

        robot.interact { item.fire() }

        assertEquals(listOf(listOf("Docker Sandbox 1")), picks)
        assertSame(session, onFx { editorArea.selectedTab })
        assertEquals(1, terminals.openCount, "no second session")
    }

    @Test
    fun `the window's own chooser is owned by the main window`(robot: FxRobot) {
        runningSandboxes()
        val item = askClaudeMenu(robot).items.single()
        robot.interact { item.fire() }
        robot.interact { mainWindow.tools.askClaude.sessionPicker = checkNotNull(realPicker) }

        try {
            // showAndWait runs a nested event loop: fired from a later FX event, answered by closing the dialog.
            Platform.runLater { item.fire() }
            eventually(robot) { assertTrue(onFx { Window.getWindows().any { it.isShowing && it !== stage } }) }
            val dialog = onFx { Window.getWindows().single { it.isShowing && it !== stage } as Stage }

            assertSame(stage, onFx { dialog.owner })
        } finally {
            onFx { Window.getWindows().filter { it.isShowing && it !== stage }.forEach { (it as? Stage)?.close() } }
        }
    }
}
