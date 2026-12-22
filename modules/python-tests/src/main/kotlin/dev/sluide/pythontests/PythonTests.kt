package dev.sluide.pythontests

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.commandruns.ShellWords
import dev.sluide.librarycode.LibraryCode
import dev.sluide.pythoncommon.isRunnablePython
import dev.sluide.pythontests.run.ProjectPaths
import dev.sluide.pythontests.run.PytestReportParser
import dev.sluide.pythontests.run.PytestRequests
import dev.sluide.pythontests.run.PytestTarget
import dev.sluide.pythontests.run.PythonProject
import dev.sluide.pythontests.run.PythonTestNavigator
import dev.sluide.pythontests.run.ReportedTests
import dev.sluide.pythontests.run.RunnerScript
import dev.sluide.pythontests.run.canRunPython
import dev.sluide.pythontests.run.displayName
import dev.sluide.pythontests.run.hasPip
import dev.sluide.pythontests.run.hasPytest
import dev.sluide.pythontests.run.isInPythonProject
import dev.sluide.pythontests.run.pythonOf
import dev.sluide.pythontests.run.pythonProject
import dev.sluide.pythontests.run.scriptCommandLine
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestOutputParser
import dev.sluide.testruns.TestRuns
import javafx.application.Platform
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.io.path.invariantSeparatorsPathString

/** The python of the login shell, for a project without a virtual environment. */
private const val PYTHON3 = "python3"

/** Folders whose files are not the project's own. Hidden folders count as such too. */
private val FOREIGN_FOLDERS = setOf("node_modules", "__pycache__")

private val log = System.getLogger(PythonTests::class.java.name)

private val NO_PROJECT_FOLDER = PythonLaunch.Problem("No project folder is open.", emptyList())

/**
 * Running Python tests and scripts (ADR 0218): what a file, a folder or one of the scan's runnables runs, as a
 * [PythonLaunch] that the window maps to the Tests tab, a terminal or a notice. One per IDE window; every method on the
 * JavaFX thread. Projects are looked up on an executor of their own, never on the FX thread.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class PythonTests internal constructor(
    /** Writes Thoreau's pytest runner if needed and names it; off the FX thread. */
    private val runner: () -> Path,
    private val parser: (folder: Path, python: String, tests: ReportedTests) -> TestOutputParser,
    /** Opens a file at a 1-based line (`TestRuns.openFile`). */
    private val openFile: (file: Path, line: Int) -> Unit,
) {
    @Autowired
    constructor(testRuns: TestRuns) : this(testRuns, RunnerScript())

    /** The window's wiring; a test names a [script] that writes elsewhere than into the user's cache. */
    internal constructor(testRuns: TestRuns, script: RunnerScript) : this(
        script::file,
        ::PytestReportParser,
        // Read at each click: the window sets it after the beans are built.
        { file, line -> testRuns.openFile(file, line) },
    )

    /** The window's project folder; set by the window. Unset: nothing applies and every launch is a problem. */
    var projectFolder: () -> Path? = { null }

    /**
     * The side of the editor area whose tab shows a file, for runs started from an editor: the Tests tab opens on the
     * other side. Set by the window; null (the right side) when unknown.
     */
    var sideOf: (Path) -> SourceSide? = { null }

    /** Runs a command in a terminal tab of this name; set by the window. Unset: nothing happens. */
    var runInTerminal: (folder: Path, name: String, command: String) -> Unit = { _, _, _ -> }

    /** Where projects are looked up and sources read; tests run it at once. */
    internal var lookups: Executor = NamedThreads.single("Python tests")

    /** Runs a step on the JavaFX thread; tests collect them. */
    internal var dispatch: (Runnable) -> Unit = Platform::runLater

    /** The project roots that run with `python3` until the window closes or they have a virtual environment. */
    private val python3Roots = mutableSetOf<Path>()

    /**
     * Whether "Run Tests" is offered on [path]: a `.py` file that pytest collects by the project's `python_files`, or a
     * folder that is or lies in a Python project ([isInPythonProject]). Never outside the project folder, in a virtual
     * environment or library code, in a hidden folder, `node_modules` or `__pycache__`. File stats and the cached config
     * only: no folder is listed.
     */
    fun appliesTo(path: Path): Boolean {
        val window = window() ?: return false
        val given = path.toAbsolutePath().normalize()
        val directory = Files.isDirectory(given)
        if (!isOwnCode(given, window)) return false
        val folders = window.relativize(if (directory) given else given.parent)
        if (folders.any { it.toString().startsWith(".") || it.toString() in FOREIGN_FOLDERS }) return false
        if (directory) return isInPythonProject(given, window)
        return Files.isRegularFile(given) && pytestNames(given).collects(given)
    }

    /**
     * Whether the main block of [file] may be run: a Python file that can run, inside the project folder, not in a
     * virtual environment or library code. File stats only.
     */
    fun runsScript(file: Path): Boolean {
        val window = window() ?: return false
        val given = file.toAbsolutePath().normalize()
        return isRunnablePython(given) && Files.isRegularFile(given) && isOwnCode(given, window)
    }

    /** Below [window] and neither in a virtual environment nor in library code. */
    private fun isOwnCode(
        path: Path,
        window: Path,
    ): Boolean =
        // LibraryCode looks at the folders above what it is given, so a folder counts itself; a file holds nothing.
        path.startsWith(window) && LibraryCode.locate(path.resolve("_"), window) == null

    /**
     * Runs the tests of [path], a test file or a folder. [done] gets the launch on the FX thread, exactly once.
     */
    fun launchFor(
        path: Path,
        done: (PythonLaunch) -> Unit,
    ) = launch(path, emptyList(), script = false, done)

    /**
     * Runs [runnable] of the editor's [file]: a test or class with all its cases for the Tests tab, a main block in a
     * terminal. [done] as above.
     */
    fun launchFor(
        file: Path,
        runnable: PythonRunnable,
        done: (PythonLaunch) -> Unit,
    ) = launch(file, runnable.names, runnable.kind == PythonRunKind.MAIN, done)

    /** Runs the project of [root] with `python3` from now on. */
    internal fun usePython3(root: Path) {
        python3Roots.add(root)
    }

    private fun window(): Path? = projectFolder()?.toAbsolutePath()?.normalize()

    private fun launch(
        path: Path,
        names: List<String>,
        script: Boolean,
        done: (PythonLaunch) -> Unit,
    ) {
        val window = window()
        if (window == null) {
            dispatch { done(NO_PROJECT_FOLDER) }
            return
        }
        lookups.execute {
            // Whatever fails, done hears of it: a click that does nothing tells nobody why.
            val found =
                runCatching { lookUp(PytestTarget(path.toAbsolutePath().normalize(), names), script, window) }
                    .onFailure { log.log(System.Logger.Level.WARNING, "Could not look up the project of $path", it) }
            dispatch {
                done(
                    when {
                        // The project may have been closed meanwhile.
                        window() != window -> NO_PROJECT_FOLDER

                        else -> found.fold(::launchOf, ::lookUpFailed)
                    },
                )
            }
        }
    }

    private fun lookUpFailed(failure: Throwable) =
        PythonLaunch.Problem(
            "Could not look up the project: ${failure.message ?: failure}",
            listOf(PythonProblemAction.Retry),
        )

    /** What the files say about a run. */
    private class Found(
        val window: Path,
        val target: PytestTarget,
        val script: Boolean,
        val project: PythonProject,
        val paths: ProjectPaths,
        /** The venv's python can be started. */
        val venvRuns: Boolean,
        val pytest: Boolean,
        val pip: Boolean,
        /** The root has a `pyproject.toml`, without which `uv sync` has nothing to do. */
        val syncable: Boolean,
        val uvLock: Boolean,
        /** The runner, or why it could not be written; `null` for a script. */
        val runner: Result<Path>?,
    )

    private fun lookUp(
        target: PytestTarget,
        script: Boolean,
        window: Path,
    ): Found {
        val project = pythonProject(target.file, window)
        val venv = project.venv
        return Found(
            window = window,
            target = target,
            script = script,
            project = project,
            paths = ProjectPaths(window, project.folder),
            venvRuns = venv != null && canRunPython(venv),
            pytest = venv != null && hasPytest(venv),
            pip = venv != null && hasPip(venv),
            syncable = project.root != null && Files.isRegularFile(project.root.resolve("pyproject.toml")),
            uvLock = project.root != null && Files.isRegularFile(project.root.resolve("uv.lock")),
            runner =
                if (script) {
                    null
                } else {
                    try {
                        Result.success(runner())
                    } catch (e: IOException) {
                        Result.failure(e)
                    }
                },
        )
    }

    private fun launchOf(found: Found): PythonLaunch {
        val root = found.project.root
        val venv = found.project.venv?.takeIf { found.venvRuns }
        // Once there is a venv to run with, the choice of python3 is over.
        if (venv != null) python3Roots.remove(root)
        if (venv == null && root != null && root !in python3Roots) return noVenv(found, root)
        if (venv != null && !found.script && !found.pytest) return noPytest(found, venv)
        val python = venv?.let { pythonOf(it).toString() } ?: PYTHON3
        val folder = found.project.folder
        if (found.script) {
            val name = found.window.relativize(found.target.file)
            return PythonLaunch.Terminal(folder, "Run $name", scriptCommandLine(python, folder, found.target.file))
        }
        val runner =
            checkNotNull(found.runner).getOrElse {
                return PythonLaunch.Problem(
                    "Could not write Thoreau's pytest runner: $it",
                    listOf(PythonProblemAction.Retry),
                )
            }
        val interpreter = venv?.fileName?.toString() ?: PYTHON3
        val requests =
            PytestRequests(found.paths, python, interpreter, runner, parser) { id, test ->
                lookups.execute {
                    val location = PythonTestNavigator.locate(found.paths.realFolder, id, test) ?: return@execute
                    val file = found.paths.of(location.file)
                    dispatch { openFile(file, location.line) }
                }
            }
        return PythonLaunch.Tests(requests.request(found.target))
    }

    /** [root] has no virtual environment, or the one it has has no python. */
    private fun noVenv(
        found: Found,
        root: Path,
    ): PythonLaunch.Problem {
        val name = displayName(root)
        val venv = found.project.venv
        val text =
            if (venv == null) {
                "No virtual environment for $name."
            } else {
                "The virtual environment ${venv.fileName} has no python."
            }
        val tab = "uv sync (${tabName(found.window, root)})"
        val sync = PythonProblemAction.RunCommand("Run uv sync", root, tab, "uv sync")
        return PythonLaunch.Problem(
            text,
            listOfNotNull(
                sync.takeIf { found.syncable },
                PythonProblemAction.Retry,
                PythonProblemAction.UsePython3(root),
            ),
        )
    }

    /**
     * The install that fits the project: uv's own for a uv project, else pip, which a venv made by uv lacks. It runs in
     * the project's [root]: `uv add` in a nested folder would make that a project of its own, with another lock and
     * environment than the run's.
     */
    private fun noPytest(
        found: Found,
        venv: Path,
    ): PythonLaunch.Problem {
        // A virtual environment is a folder in its project's root.
        val root = venv.parent
        val python = ShellWords.quote(pythonOf(venv).toString())
        val (label, command) =
            when {
                found.uvLock -> "Run uv add --dev pytest" to "uv add --dev pytest"
                found.pip -> "Run pip install pytest" to "$python -m pip install pytest"
                else -> "Run uv pip install pytest" to "uv pip install --python $python pytest"
            }
        val tab = "Install pytest (${tabName(found.window, root)})"
        return PythonLaunch.Problem(
            "pytest is not installed in ${venv.fileName}.",
            listOf(PythonProblemAction.RunCommand(label, root, tab, command), PythonProblemAction.Retry),
        )
    }
}

/** How a terminal tab names the project of [root], so that two projects of one name get a tab each. */
private fun tabName(
    window: Path,
    root: Path,
): String = window.relativize(root).invariantSeparatorsPathString.ifEmpty { displayName(root) }
