package dev.sluide.dockersandbox

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.dockersandbox.ask.DockerSandboxSessions
import dev.sluide.editors.area.EditorTab
import dev.sluide.settings.FontSettings
import dev.sluide.settings.SettingsStore
import dev.sluide.terminal.TerminalStartException
import dev.sluide.terminal.Terminals
import dev.sluide.terminal.settings.TerminalScrollSettings
import dev.sluide.testsupport.LogCapture
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CompletableFuture
import java.util.logging.Level
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.readLines
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Starts sandboxes in real terminals with a stub `sbx`, put on the `PATH` by the `.profile` of a test home folder, like
 * a user's login shell finds the real one. Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class DockerSandboxUiTest {
    @TempDir
    lateinit var root: Path

    private val home by lazy { root.resolve("home").createDirectories() }
    private val project by lazy { home.resolve("project").createDirectories() }
    private val terminals by lazy {
        val store = SettingsStore(root.resolve("settings.properties"))
        Terminals(FontSettings(store, FontSettings.systemDefaults()), TerminalScrollSettings(store))
    }
    private lateinit var pane: StackPane

    @AfterEach
    fun close() = terminals.close()

    @Start
    fun start(stage: Stage) {
        pane = StackPane(Label())
        stage.scene = Scene(pane, 800.0, 400.0)
        stage.show()
    }

    private val calls by lazy { root.resolve("sbx-calls.txt") }

    /** The environment of the sandboxes' shells; tests may change it. */
    private val environment = System.getenv().toMutableMap()

    /**
     * A sandbox whose shells find a stub `sbx` that records its folder and arguments in [calls], then runs [then]
     * (shell lines).
     */
    private fun sandbox(then: String = ""): DockerSandbox {
        val bin = root.resolve("bin").createDirectories()
        bin.resolve("sbx").apply {
            writeText("#!/bin/sh\necho \"$(pwd -P): $*\" >> '$calls'\n$then")
            setPosixFilePermissions(PosixFilePermissions.fromString("rwxr-xr-x"))
        }
        home.resolve(".profile").writeText("PATH=\"$bin:\$PATH\"\nexport PATH\n")
        environment += mapOf("HOME" to home.toString(), "SHELL" to "/bin/sh")
        return DockerSandbox(terminals, home, environment, CompletableFuture.completedFuture(true))
    }

    private fun run(
        robot: FxRobot,
        action: SandboxAction,
        sandbox: DockerSandbox = sandbox(),
    ): EditorTab = run(robot) { sandbox.open(action, project) }

    private fun run(
        robot: FxRobot,
        start: () -> EditorTab,
    ): EditorTab {
        lateinit var tab: EditorTab
        robot.interact {
            tab = start()
            pane.children.setAll(tab.content)
        }
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (!tab.title.value.endsWith("(exited)")) {
            check(System.nanoTime() < deadline) { "${tab.title.value} did not end" }
            Thread.sleep(50)
            WaitForAsyncUtils.waitForFxEvents()
        }
        return tab
    }

    @Test
    fun `Claude Code runs sbx run claude in the project folder`(robot: FxRobot) {
        val tab = run(robot, SandboxAction.CLAUDE_CODE)

        assertEquals("Docker Sandbox 1 (exited)", tab.title.value)
        assertTrue(tab.closeRequested.value, "the stub sbx exits with 0, so the tab asks to be closed")
        assertEquals(listOf("${project.toRealPath()}: run claude ."), calls.readLines())
    }

    @Test
    fun `Environment runs sbx env run in the project folder`(robot: FxRobot) {
        project.resolve("sbxenv.yaml").createFile()

        val tab = run(robot, SandboxAction.ENVIRONMENT)

        assertEquals("Docker Sandbox 1 (exited)", tab.title.value)
        assertTrue(tab.closeRequested.value, "the stub sbx exits with 0, so the tab asks to be closed")
        assertEquals(listOf("${project.toRealPath()}: env run"), calls.readLines())
    }

    @Test
    fun `tabs share one number counter whatever the action`(robot: FxRobot) {
        project.resolve("sbxenv.yaml").createFile()
        val sandbox = sandbox()

        val titles =
            listOf(SandboxAction.CLAUDE_CODE, SandboxAction.CLAUDE_CODE, SandboxAction.ENVIRONMENT)
                .map { run(robot, it, sandbox).title.value }

        assertEquals(
            listOf("Docker Sandbox 1 (exited)", "Docker Sandbox 2 (exited)", "Docker Sandbox 3 (exited)"),
            titles,
        )
    }

    @Test
    fun `the Management Console runs bare sbx in the home folder in the tab SBX`(robot: FxRobot) {
        val sandbox = sandbox()

        val tab = run(robot) { sandbox.openConsole() }

        assertEquals("SBX (exited)", tab.title.value)
        assertTrue(tab.closeRequested.value, "the stub sbx exits with 0, so the tab asks to be closed")
        assertEquals(listOf("${home.toRealPath()}: "), calls.readLines())
    }

    @Test
    fun `sessions are the running tabs of both actions, oldest first, not the console's`(robot: FxRobot) {
        project.resolve("sbxenv.yaml").createFile()
        // Each stub sbx waits for a line, then exits with 1, so its tab stays open, "(exited 1)".
        val sandbox = sandbox(then = "read line\nexit 1\n")
        lateinit var tabs: List<EditorTab>
        robot.interact {
            tabs =
                listOf(
                    sandbox.open(SandboxAction.CLAUDE_CODE, project),
                    sandbox.openConsole(),
                    sandbox.open(SandboxAction.ENVIRONMENT, project),
                    sandbox.open(SandboxAction.CLAUDE_CODE, project),
                )
        }
        val (first, _, second, third) = tabs
        robot.interact { assertEquals(listOf(first, second, third), sandbox.sessions) }
        robot.interact { assertEquals(sandbox.sessions, DockerSandboxSessions(sandbox).running, "Ask Claude's view") }

        robot.interact { assertNotNull(terminals.program(second)).paste("\n") }
        eventually { assertEquals("Docker Sandbox 2 (exited 1)", second.title.value) }
        robot.interact { assertEquals(listOf(first, third), sandbox.sessions, "an ended session") }

        robot.interact { first.dispose() }
        robot.interact { assertEquals(listOf(third), sandbox.sessions, "a closed session") }
    }

    @Test
    fun `Ask Claude starts a session of the sandbox and waits for its input box in a task row`(robot: FxRobot) {
        val tasks = BackgroundTasks.forTests()
        val opened = mutableListOf<EditorTab>()
        val askClaude =
            AskClaude(
                // The stub sbx never shows Claude Code's input box, so the prompt waits.
                sandbox(then = "read line\n"),
                terminals,
                tasks,
                openTab = { tab ->
                    opened += tab
                    pane.children.setAll(tab.content)
                },
                selectTab = {},
                showError = { error("unexpected error: $it") },
                dialogOwner = { null },
            )

        robot.interact { askClaude.ask("PROMPT", project) }

        val tab = opened.single()
        assertEquals("Docker Sandbox 1", tab.title.value.substringBefore(" ("))
        robot.interact {
            assertEquals(listOf("Waiting for ${tab.title.value}"), tasks.shown.map { it.name.value })
            assertNotNull(terminals.program(tab), "the delivery looks the program up through the window's terminals")
        }
        robot.interact { askClaude.close() }
        robot.interact { assertEquals(emptyList(), tasks.shown.toList(), "closing drops the waiting prompt") }
        tasks.close()
    }

    /** A setup that hands out one addition and records what happens to it. */
    private class RecordingSetup : SessionSetup {
        val started = mutableListOf<EditorTab>()
        var ends = 0

        override fun prepare(
            action: SandboxAction,
            folder: Path,
        ) = SessionAddition(
            prefix = "sbx prefixed; ",
            argumentsSuffix = " -- --mcp-config \"\$SLUIDE_MCP_CONFIG\"",
            environment = mapOf("SLUIDE_MCP_CONFIG" to "secret-token"),
            started = { started += it },
            ended = { ends++ },
        )
    }

    @Test
    fun `a session takes the setup's prefix, arguments and environment and is told its start and end`(robot: FxRobot) {
        val setup = RecordingSetup()
        val sandbox = sandbox().apply { sessionSetup = setup }

        val tab = run(robot, SandboxAction.CLAUDE_CODE, sandbox)

        assertEquals(
            listOf("prefixed", "run claude . -- --mcp-config secret-token").map { "${project.toRealPath()}: $it" },
            calls.readLines(),
        )
        assertEquals(listOf(tab), setup.started)
        eventually { assertEquals(1, setup.ends) }
        assertEquals(
            "Terminal in $project: sbx prefixed; sbx run claude . -- --mcp-config \"\$SLUIDE_MCP_CONFIG\"",
            tab.tooltip,
        )
    }

    @Test
    fun `closing a running session's tab tells the setup its end once`(robot: FxRobot) {
        val setup = RecordingSetup()
        val sandbox = sandbox(then = "read line\n").apply { sessionSetup = setup }
        lateinit var tab: EditorTab
        robot.interact { tab = sandbox.open(SandboxAction.CLAUDE_CODE, project) }
        assertEquals(0, setup.ends)

        robot.interact { tab.dispose() }

        eventually { assertEquals(1, setup.ends) }
    }

    @Test
    fun `a session that cannot be started tells the setup its end at once`(robot: FxRobot) {
        val setup = RecordingSetup()
        val sandbox = sandbox().apply { sessionSetup = setup }
        environment["SHELL"] = root.resolve("no-shell").toString()

        robot.interact {
            assertFailsWith<TerminalStartException> { sandbox.open(SandboxAction.CLAUDE_CODE, project) }
        }

        assertEquals(1, setup.ends)
        assertEquals(emptyList(), setup.started)
    }

    @Test
    fun `a session whose setup fails on being told its start still opens and is told its end once`(robot: FxRobot) {
        var ends = 0
        val sandbox =
            sandbox().apply {
                sessionSetup =
                    SessionSetup { _, _ ->
                        SessionAddition("", "", emptyMap(), started = { error("no such tab") }, ended = { ends++ })
                    }
            }

        LogCapture(DockerSandbox::class.java.name).use { log ->
            val tab = run(robot, SandboxAction.CLAUDE_CODE, sandbox)

            assertEquals("Docker Sandbox 1 (exited)", tab.title.value)
            eventually { assertEquals(1, ends) }
            assertEquals(listOf(Level.SEVERE to "Telling the session's start failed"), log.lines)
        }
    }

    private fun eventually(assertion: () -> Unit) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (true) {
            WaitForAsyncUtils.waitForFxEvents()
            try {
                return assertion()
            } catch (e: AssertionError) {
                if (System.nanoTime() > deadline) throw e
                Thread.sleep(50)
            }
        }
    }

    @Test
    fun `a sandbox whose shell cannot be started opens no tab and uses up no number`(robot: FxRobot) {
        val sandbox = sandbox()
        environment["SHELL"] = root.resolve("no-shell").toString()

        robot.interact {
            assertFailsWith<TerminalStartException> { sandbox.open(SandboxAction.CLAUDE_CODE, project) }
        }
        assertEquals(0, terminals.openCount)

        environment["SHELL"] = "/bin/sh"
        assertEquals("Docker Sandbox 1 (exited)", run(robot, SandboxAction.CLAUDE_CODE, sandbox).title.value)
    }
}
