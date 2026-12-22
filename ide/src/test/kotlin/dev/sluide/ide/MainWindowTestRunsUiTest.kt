package dev.sluide.ide

import dev.sluide.commandruns.ShellWords
import dev.sluide.editors.area.EditorTab
import dev.sluide.fileexplorer.FolderActionResult
import dev.sluide.pythontests.PythonRunKind
import dev.sluide.pythontests.PythonRunnable
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestNode
import dev.sluide.testruns.TestNodeKind
import dev.sluide.testruns.UnsavedAnswer
import dev.sluide.testruns.editor.RUN_MARK_STYLE_CLASS
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.name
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
 * UI tests of the main window's test runs (ADR 0217, 0218): the explorer's Run Tests and the editors' ▶, the Tests tab
 * beside the source, the unsaved question and the links into sources. The process of a run cannot be faked from this
 * module, so stand-in shell scripts answer: a `cargo`, chosen as the cargo path of the settings, and the
 * `.venv/bin/python` of a Python project. Needs a display, see the `uiTest` task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowTestRunsUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    /** Reads [read] on the FX thread, where the controls may be read; not from inside `eventually`. */
    private fun <T> onFx(read: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { read() }).get()

    private val source =
        "pub fn add(a: i32, b: i32) -> i32 {\n    a + b\n}\n\n#[test]\nfn it_adds() {\n    assert_eq!(add(1, 1), 2);\n}\n"

    /**
     * The project as the window opens it: through a link, as a project under `/tmp` on macOS is. Cargo prints real
     * paths, so every test here also checks that the window gets its own form back (ADR 0217).
     */
    private val window: Path by lazy { Files.createSymbolicLink(otherProject.resolve("linked"), project) }

    private val lib get() = window.resolve("src/lib.rs")

    /**
     * A package `demo` with one passing test, `it_adds` on line 6 of its `src/lib.rs`, and a stand-in cargo for it.
     * The stand-in prints, with real paths as cargo does, what cargo 1.100.1 printed for this package when the answers were recorded (2026-12-20):
     * `cargo metadata --no-deps --format-version 1`, trimmed to the fields `CargoMetadata` reads, and
     * `cargo test --no-fail-fast -p demo --lib -- --show-output`, as in `modules/rust-tests/.../libtest/`.
     */
    private fun scratchPackage(): Path {
        val real = project.toRealPath()
        project.resolve("Cargo.toml").writeText("[package]\nname = \"demo\"\nversion = \"0.1.0\"\nedition = \"2021\"\n")
        lib.apply {
            parent.createDirectories()
            writeText(source)
        }
        val id = "path+file://$real#0.1.0"
        val target =
            """{"kind":["lib"],"crate_types":["lib"],"name":"demo","src_path":"$real/src/lib.rs",""" +
                """"edition":"2021","doc":true,"doctest":true,"test":true}"""
        val metadata =
            """{"packages":[{"name":"demo","version":"0.1.0","id":"$id","dependencies":[],"targets":[$target],""" +
                """"features":{},"manifest_path":"$real/Cargo.toml","edition":"2021"}],""" +
                """"workspace_members":["$id"],"workspace_default_members":["$id"],"resolve":null,""" +
                """"target_directory":"$real/target","version":1,"workspace_root":"$real","metadata":null}"""
        val testOutput =
            "   Compiling demo v0.1.0 ($real)\n" +
                "    Finished `test` profile [unoptimized + debuginfo] target(s) in 0.10s\n" +
                "     Running unittests src/lib.rs " +
                "(target/debug/build/demo/426bc9917dc3c975/out/demo-426bc9917dc3c975)\n\n" +
                "running 1 test\ntest it_adds ... ok\n\nsuccesses:\n\nsuccesses:\n    it_adds\n\n" +
                "test result: ok. 1 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s\n"
        return standInCargo(
            "case \"\$1\" in\n" +
                "metadata) cat <<'EOF'\n$metadata\nEOF\n;;\n" +
                "test) cat <<'EOF'\n$testOutput\nEOF\n;;\n" +
                "esac",
        )
    }

    private fun runTestsOfFile() =
        fileExplorer.fileActions
            .single { it.label == "Run Tests" }
            .perform(lib)

    /** The Tests tab; on the FX thread. */
    private fun testsTab(): EditorTab? = editorArea.tabs.firstOrNull { it.title.value == "Tests" }

    private fun tests(node: TestNode): List<TestNode> =
        if (node.kind == TestNodeKind.TEST) listOf(node) else node.children.flatMap(::tests)

    @Test
    fun `Run Tests of a Rust file runs its package in a Tests tab on the right, and a result opens its source`(
        robot: FxRobot,
    ) {
        val cargo = scratchPackage()
        robot.interact {
            projectService.open(window)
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
        assertTrue(onFx { area.isFocused }, "a run does not take the focus")
        eventually(robot) {
            assertEquals(
                1,
                run.state
                    .get()
                    .passed
                    .get(),
            )
        }
        val state = onFx { run.state.get() }
        assertTrue(state.label.startsWith("cargo test"), state.label)
        // The settings' cargo runs, not the login shell's (which this machine may have, too).
        assertTrue(assertNotNull(state.request).commandLine.startsWith("${ShellWords.quote(cargo.toString())} test"))
        val test = onFx { state.suites.flatMap(::tests).single() }
        assertEquals(0, onFx { area.currentParagraph })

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
            projectService.open(window)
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
    }

    @Test
    fun `Save and Test starts no run when a file cannot be saved, and the error is shown`(robot: FxRobot) {
        scratchPackage()
        robot.interact {
            projectService.open(window)
            editorArea.open(lib)
        }
        robot.interact { shownArea(robot).appendText("// edited\n") }
        val errors = mutableListOf<String>()
        mainWindow.showError = { _, message -> errors += message }
        val run = testRunsOfWindows.single()
        run.askUnsaved = { _, _, _ -> UnsavedAnswer.SAVE }
        // The folder of the file becomes a plain file, so that writing it fails.
        lib.deleteExisting()
        val src = project.resolve("src").also { it.deleteExisting() }
        src.writeText("not a folder")

        robot.interact { runTestsOfFile() }

        eventually(robot) { assertTrue(errors.single().startsWith("lib.rs could not be saved."), "the save error") }
        assertEquals("", onFx { run.state.get().label })
        assertNull(onFx { testsTab() })
    }

    @Test
    fun `Cancel on the unsaved question starts no run and leaves the file unsaved`(robot: FxRobot) {
        scratchPackage()
        robot.interact {
            projectService.open(window)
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
        assertEquals("", onFx { run.state.get().label })
        assertEquals(source, lib.readText())
        assertNull(onFx { testsTab() })
    }

    @Test
    fun `a folder's Run Tests leaves the tree alone, and a problem shows as a notice in the Tests tab on the right`(
        robot: FxRobot,
    ) {
        // A cargo that cannot list the packages: the launch ends in a notice instead of a run. Real cargo does the same
        // for an invalid manifest (`[package]` with a name only, checked with cargo 1.100.1): `cargo metadata` prints
        // `error: failed to parse manifest at …` on stderr and exits with 101. The real "No cargo found." needs a
        // machine without cargo, which the window cannot be given here.
        project.resolve("Cargo.toml").writeText("[package]\nname = \"demo\"\n")
        standInCargo("echo \"error: failed to parse manifest at $project/Cargo.toml\" >&2\nexit 101")
        // Without an open file the Tests tab would be the only one, on the left.
        val notes = project.resolve("notes.txt").apply { writeText("x") }
        robot.interact {
            projectService.open(project)
            editorArea.open(notes)
        }
        // One item of this label per language: the one the menu shows is the one that applies.
        val action =
            onFx {
                fileExplorer.folderActions.single { it.label == "Run Tests" && it.appliesTo?.invoke(project) == true }
            }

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
    fun `Run Tests shows for a Rust file and folder in a Cargo package, and not for anything outside one`(
        robot: FxRobot,
    ) {
        val package1 =
            project
                .resolve("pkg")
                .resolve("src")
                .createDirectories()
                .parent
        package1.resolve("Cargo.toml").writeText("[package]\nname = \"pkg\"\n")
        package1.resolve("src/lib.rs").writeText("")
        val docs = project.resolve("docs").createDirectories()
        docs.resolve("example.rs").writeText("")
        docs.resolve("notes.txt").writeText("x")
        package1.resolve("src/notes.txt").writeText("x")
        robot.interact { projectService.open(project) }
        val file = fileExplorer.fileActions.single { it.label == "Run Tests" }
        val folder = { path: Path ->
            onFx {
                fileExplorer.folderActions.any {
                    val runs = it.label.startsWith("Run ")
                    runs && it.appliesTo?.invoke(path) == true
                }
            }
        }

        assertTrue(onFx { file.appliesTo(package1.resolve("src/lib.rs")) })
        assertFalse(onFx { file.appliesTo(package1.resolve("src/notes.txt")) }, "not a Rust file")
        assertFalse(onFx { file.appliesTo(docs.resolve("example.rs")) }, "a Rust file outside any package")
        assertTrue(folder(package1))
        assertTrue(folder(package1.resolve("src")))
        assertFalse(folder(docs), "a folder outside any package")
        assertFalse(folder(project), "the project folder holds no Cargo.toml itself")
    }

    @Test
    fun `the window gives RustTests and PythonTests its folder and the side of a file, and TestRuns its window`(
        robot: FxRobot,
    ) {
        scratchPackage()
        val run = testRunsOfWindows.single()
        robot.interact { projectService.open(project) }
        val tests = rustTestsOfWindows.single()

        assertEquals(project, onFx { tests.projectFolder() })
        assertNull(onFx { tests.sideOf(lib) })
        robot.interact { editorArea.open(lib) }
        assertEquals(SourceSide.LEFT, onFx { tests.sideOf(lib) })
        val python = pythonTestsOfWindows.single()
        assertEquals(project, onFx { python.projectFolder() })
        assertEquals(SourceSide.LEFT, onFx { python.sideOf(lib) })
        assertSame(stage, onFx { run.dialogOwner() })
    }

    /**
     * A pip project `calc` with a test file and a script, and a stand-in for its venv's python: a shell script that
     * writes its folder and arguments into `ran.txt`. The venv counts as one with pytest by its files.
     */
    private fun scratchPythonProject() {
        project.resolve("pyproject.toml").writeText("[project]\nname = \"calc\"\n")
        project
            .resolve("tests")
            .createDirectories()
            .resolve("test_calc.py")
            .writeText("def test_add():\n    pass\n")
        project.resolve("main.py").writeText("if __name__ == \"__main__\":\n    print(1)\n")
        val venv = project.resolve(".venv")
        venv.resolve("lib/python3.13/site-packages/pytest").createDirectories()
        venv.resolve("pyvenv.cfg").writeText("home = /usr/bin\n")
        venv.resolve("bin").createDirectories().resolve("python").apply {
            writeText("#!/bin/sh\nprintf '%s\\n' \"\$PWD\" \"\$@\" > ran.txt\n")
            toFile().setExecutable(true)
        }
    }

    /** What the stand-in python wrote; empty before it ran. */
    private fun ran(): List<String> =
        project.resolve("ran.txt").let { if (it.exists()) it.readText().lines() else emptyList() }

    @Test
    fun `Run Tests of a Python test file runs pytest of the venv in its project's folder, in a Tests tab`(
        robot: FxRobot,
    ) {
        scratchPythonProject()
        robot.interact { projectService.open(project) }
        val run = testRunsOfWindows.single()
        val test = project.resolve("tests/test_calc.py")
        val action = fileExplorer.fileActions.single { it.label == "Run Tests" }
        assertTrue(onFx { action.appliesTo(test) })
        assertFalse(onFx { action.appliesTo(project.resolve("main.py")) }, "not a test file")

        robot.interact { action.perform(test) }

        eventually(robot) {
            assertNotNull(testsTab())
            val lines = ran()
            assertEquals(project.toRealPath().toString(), lines.firstOrNull())
            assertTrue(lines[1].endsWith("runner.py"), lines[1])
            assertEquals("tests/test_calc.py", lines[2])
        }
        assertEquals("pytest tests/test_calc.py", onFx { run.state.get().label })
    }

    @Test
    fun `Run main of a Python file opens its terminal tab, which the next run uses again`(robot: FxRobot) {
        scratchPythonProject()
        robot.interact { projectService.open(project) }
        val main = project.resolve("main.py")
        val script = PythonRunnable(PythonRunKind.MAIN, emptyList(), 0, 0..1)

        fun runTabs() = editorArea.tabs.filter { it.title.value.startsWith("Run main.py") }

        fun launch() = robot.interact { pythonLaunchersOfWindows.single().launch(main, script, null) }

        launch()
        eventually(robot) { assertEquals(1, runTabs().size) }
        val first = onFx { runTabs().single() }
        eventually(robot) {
            assertEquals("main.py", ran().getOrNull(1))
            assertTrue(terminals.hasEnded(first))
        }
        project.resolve("ran.txt").deleteExisting()

        launch()

        eventually(robot) {
            assertFalse(first === runTabs().singleOrNull())
            assertEquals("main.py", ran().getOrNull(1))
        }
        assertEquals(1, onFx { runTabs().size })
    }

    @Test
    fun `a folder of both languages gets an item for each, a folder of one gets Run Tests`(robot: FxRobot) {
        scratchPythonProject()
        val both = project.resolve("native").createDirectories()
        both.resolve("Cargo.toml").writeText("[package]\nname = \"native\"\n")
        robot.interact { projectService.open(project) }

        fun items(folder: Path) =
            onFx {
                fileExplorer.folderActions.filter { it.label.startsWith("Run") && it.appliesTo?.invoke(folder) == true }
            }

        assertEquals(listOf("Run Rust Tests", "Run Python Tests"), items(both).map { it.label })
        assertEquals(listOf("Run Tests"), items(project.resolve("tests")).map { it.label })
    }

    /** Clicks [node] with the primary button: pressed, released and clicked at its centre. */
    private fun click(
        robot: FxRobot,
        node: Node,
    ) = robot.interact {
        val screen = node.localToScreen(node.boundsInLocal)
        val scene = node.localToScene(node.boundsInLocal)
        for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            Event.fireEvent(
                node,
                MouseEvent(
                    type,
                    scene.centerX,
                    scene.centerY,
                    screen.centerX,
                    screen.centerY,
                    MouseButton.PRIMARY,
                    1,
                    false,
                    false,
                    false,
                    false,
                    true,
                    false,
                    false,
                    true,
                    false,
                    true,
                    null,
                ),
            )
        }
    }

    @Test
    fun `the run mark of a Python test in a file on the right runs it, with the Tests tab on the left`(robot: FxRobot) {
        scratchPythonProject()
        val test = project.resolve("tests/test_calc.py")
        robot.interact {
            projectService.open(project)
            editorArea.open(project.resolve("main.py"))
            editorArea.open(test)
        }
        moveToRight(robot, test.name)
        assertEquals(true, onFx { editorArea.isOnRight(test) })

        // main.py, on the left, has a ▶ of its own.
        fun testMark() =
            robot.lookup(".$RUN_MARK_STYLE_CLASS").queryAll<Node>().firstOrNull { it.scene != null && isRight(it) }
        eventually(robot) { assertNotNull(testMark()) }

        click(robot, onFx { assertNotNull(testMark()) })

        eventually(robot) {
            assertEquals("tests/test_calc.py::test_add", ran().getOrNull(2))
            assertEquals(false, editorArea.isOnRight(assertNotNull(testsTab())))
        }
    }

    /** Whether [node] is painted in the right half of the window. */
    private fun isRight(node: Node) = node.localToScene(node.boundsInLocal).centerX > node.scene.width / 2
}
