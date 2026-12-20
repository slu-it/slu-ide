package dev.sluide.ide

import dev.sluide.editors.area.EditorTab
import dev.sluide.fileexplorer.FolderActionResult
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestNode
import dev.sluide.testruns.TestNodeKind
import dev.sluide.testruns.UnsavedAnswer
import javafx.scene.control.Label
import javafx.stage.Stage
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * UI tests of the main window's test runs (ADR 0217): the explorer's Run Tests, the Tests tab beside the source, the
 * unsaved question and the links into sources. They run the real cargo of `~/.cargo/bin` on a scratch package, as
 * the process of a run cannot be faked from this module. Needs a display, see the `uiTest` task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowTestRunsUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    private val source =
        "pub fn add(a: i32, b: i32) -> i32 {\n    a + b\n}\n\n#[test]\nfn it_adds() {\n    assert_eq!(add(1, 1), 2);\n}\n"

    private val lib get() = project.resolve("src/lib.rs")

    /** A package `demo` with one passing test, `it_adds` on line 6 of its `src/lib.rs`, and the real cargo chosen. */
    private fun scratchPackage() {
        val cargo = Path.of(System.getProperty("user.home"), ".cargo/bin/cargo")
        assumeTrue(Files.isExecutable(cargo), "no cargo in ~/.cargo/bin")
        cargoSettings.apply(cargo.toString())
        project.resolve("Cargo.toml").writeText("[package]\nname = \"demo\"\nversion = \"0.1.0\"\nedition = \"2021\"\n")
        lib.apply {
            parent.createDirectories()
            writeText(source)
        }
    }

    private fun runTestsOfFile() =
        fileExplorer.fileActions
            .single { it.label == "Run Tests" }
            .perform(lib)

    private fun testsTab(): EditorTab? = editorArea.tabs.firstOrNull { it.title.value == "Tests" }

    private fun tests(node: TestNode): List<TestNode> =
        if (node.kind == TestNodeKind.TEST) listOf(node) else node.children.flatMap(::tests)

    @Test
    fun `Run Tests of a Rust file runs its package in a Tests tab on the right, and a result opens its source`(
        robot: FxRobot,
    ) {
        scratchPackage()
        robot.interact {
            projectService.open(project)
            editorArea.open(lib)
        }
        val area = shownArea(robot)
        eventually(robot) { assertTrue(area.isFocused) }
        val run = testRunsOfWindows.single()

        robot.interact { runTestsOfFile() }

        eventually(robot) {
            val tab = assertNotNull(testsTab())
            assertEquals(true, editorArea.isOnRight(tab))
        }
        assertTrue(area.isFocused, "a run does not take the focus")
        // Real cargo builds the package first.
        eventually(robot, seconds = 120) {
            assertEquals(
                1,
                run.state
                    .get()
                    .passed
                    .get(),
            )
        }
        val state = run.state.get()
        assertTrue(state.label.startsWith("cargo test"), state.label)
        val test = state.suites.flatMap(::tests).single()
        assertEquals(0, area.currentParagraph)

        robot.interact { assertNotNull(state.request?.navigate)(assertNotNull(test.id)) }

        eventually(robot) {
            assertEquals(5, area.currentParagraph, "the line of fn it_adds")
            assertTrue(area.isFocused)
        }
    }

    @Test
    fun `an unsaved file under the package is asked about, and Save and Test saves it before the run starts`(
        robot: FxRobot,
    ) {
        scratchPackage()
        robot.interact {
            projectService.open(project)
            editorArea.open(lib)
        }
        val area = shownArea(robot)
        robot.interact { area.appendText("// edited\n") }
        val asked = mutableListOf<Triple<String, String, Int>>()
        val run = testRunsOfWindows.single()
        run.askUnsaved = { question, verb, files ->
            asked += Triple(question, verb, files)
            UnsavedAnswer.SAVE
        }

        robot.interact { runTestsOfFile() }

        eventually(robot) {
            assertTrue(
                run.state
                    .get()
                    .label
                    .startsWith("cargo test"),
            )
        }
        assertEquals(listOf(Triple("lib.rs has unsaved changes.", "Test", 1)), asked)
        assertEquals(source + "// edited\n", lib.readText())
        // Not to wait for the whole run.
        robot.interact { run.stop() }
    }

    @Test
    fun `Cancel on the unsaved question starts no run and leaves the file unsaved`(robot: FxRobot) {
        scratchPackage()
        robot.interact {
            projectService.open(project)
            editorArea.open(lib)
        }
        robot.interact { shownArea(robot).appendText("// edited\n") }
        val asked = mutableListOf<String>()
        val run = testRunsOfWindows.single()
        run.askUnsaved = { question, _, _ ->
            asked += question
            UnsavedAnswer.CANCEL
        }

        robot.interact { runTestsOfFile() }

        eventually(robot) { assertEquals(listOf("lib.rs has unsaved changes."), asked) }
        assertEquals("", run.state.get().label)
        assertEquals(source, lib.readText())
        assertNull(testsTab())
    }

    @Test
    fun `a folder's Run Tests leaves the tree alone, and a problem shows as a notice in the Tests tab on the right`(
        robot: FxRobot,
    ) {
        // A cargo that cannot list the packages: the launch ends in a notice instead of a run. The real "No cargo
        // found." needs a machine without cargo, which the window cannot be given here.
        project.resolve("Cargo.toml").writeText("[package]\nname = \"demo\"\n")
        val cargo =
            home.resolve("bin/cargo").apply {
                parent.createDirectories()
                writeText("#!/bin/sh\necho boom >&2\nexit 1\n")
                toFile().setExecutable(true)
            }
        cargoSettings.apply(cargo.toString())
        // Without an open file the Tests tab would be the only one, on the left.
        val notes = project.resolve("notes.txt").apply { writeText("x") }
        robot.interact {
            projectService.open(project)
            editorArea.open(notes)
        }
        val action = fileExplorer.folderActions.single { it.label == "Run Tests" }
        assertTrue(assertNotNull(action.appliesTo)(project))

        var result: FolderActionResult? = null
        robot.interact { result = action.perform(project) }

        assertSame(FolderActionResult.NONE, result)
        eventually(robot) {
            val tab = assertNotNull(testsTab())
            assertEquals(true, editorArea.isOnRight(tab))
            val texts = robot.lookup(".label").queryAllAs(Label::class.java).map { it.text.orEmpty() }
            assertTrue(texts.any { it.startsWith("Could not load the packages:") }, texts.toString())
        }
    }

    @Test
    fun `Run Tests shows only for a Rust file and folder in a Cargo package`(robot: FxRobot) {
        scratchPackage()
        project.resolve("notes.txt").writeText("x")
        project.resolve("docs").createDirectories()
        robot.interact { projectService.open(project) }
        val file = fileExplorer.fileActions.single { it.label == "Run Tests" }
        val folder = fileExplorer.folderActions.single { it.label == "Run Tests" }

        assertTrue(file.appliesTo(lib))
        assertFalse(file.appliesTo(project.resolve("notes.txt")))
        assertTrue(assertNotNull(folder.appliesTo)(project.resolve("src")))
        assertTrue(assertNotNull(folder.appliesTo)(project))
    }

    @Test
    fun `the window gives RustTests its folder and the side of an open file, and TestRuns its window`(robot: FxRobot) {
        scratchPackage()
        val run = testRunsOfWindows.single()
        robot.interact { projectService.open(project) }
        val tests = rustTestsOfWindows.single()

        assertEquals(project, tests.projectFolder())
        assertNull(tests.sideOf(lib))
        robot.interact { editorArea.open(lib) }
        assertEquals(SourceSide.LEFT, tests.sideOf(lib))
        assertSame(stage, run.dialogOwner())
    }

    @Test
    fun `a Cargo view's terminal run is reused by name, asked while it runs and then replaced`(robot: FxRobot) {
        val runInTerminal = cargoViews.single().runInTerminal
        val questions = mutableListOf<String>()
        var stop = false
        mainWindow.tools.confirmStop = { _, name ->
            questions += name
            stop
        }
        robot.interact { projectService.open(project) }

        robot.interact { runInTerminal(project, "Run demo", "sleep 60") }
        val first = editorArea.tabs.single { it.title.value == "Run demo" }
        robot.interact { runInTerminal(project, "Run demo", "sleep 60") }

        assertEquals(listOf("Run demo"), questions)
        assertSame(first, editorArea.tabs.single { it.title.value == "Run demo" }, "no stop on Cancel")
        stop = true
        robot.interact { runInTerminal(project, "Run demo", "sleep 60") }

        assertEquals(listOf("Run demo", "Run demo"), questions)
        val second = editorArea.tabs.single { it.title.value == "Run demo" }
        assertFalse(first === second)
        assertEquals(1, terminals.openCount)
    }
}
