package dev.sluide.pythontests

import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRunAction
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testruns.TestRuns
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path

/** The verb of a script's run in the unsaved files' question. */
private const val RUN_VERB = "Run"

/** The launches [PythonTestLauncher] maps: [PythonTests]' in the window, a fake in tests. */
internal interface PythonLaunches {
    fun launchFor(
        path: Path,
        done: (PythonLaunch) -> Unit,
    )

    fun launchFor(
        file: Path,
        runnable: PythonRunnable,
        done: (PythonLaunch) -> Unit,
    )

    fun usePython3(root: Path)

    fun runInTerminal(
        folder: Path,
        name: String,
        command: String,
    )
}

/** Where a launch goes besides the terminals: the Tests tab. Tests fake it. */
internal interface PythonLaunchTargets {
    fun run(
        request: TestRunRequest,
        fromSide: SourceSide?,
    )

    /** The call it returns removes this notice if it still shows (`TestRuns.noticeRemover`). */
    fun showNotice(
        text: String,
        actions: List<TestRunAction>,
        fromSide: SourceSide?,
    ): () -> Unit

    /** Asks about the unsaved files under [root] before [verb] runs there; `true` to go on (`TestRuns.askToSaveUnder`). */
    fun askToSaveUnder(
        root: Path,
        verb: String,
    ): Boolean
}

/** The window's [PythonTests]; the terminals are what the window gave it. */
internal class WindowLaunches(
    private val tests: PythonTests,
) : PythonLaunches {
    override fun launchFor(
        path: Path,
        done: (PythonLaunch) -> Unit,
    ) = tests.launchFor(path, done)

    override fun launchFor(
        file: Path,
        runnable: PythonRunnable,
        done: (PythonLaunch) -> Unit,
    ) = tests.launchFor(file, runnable, done)

    override fun usePython3(root: Path) = tests.usePython3(root)

    override fun runInTerminal(
        folder: Path,
        name: String,
        command: String,
    ) = tests.runInTerminal(folder, name, command)
}

/** The window's [TestRuns]. */
internal class WindowTargets(
    private val testRuns: TestRuns,
) : PythonLaunchTargets {
    override fun run(
        request: TestRunRequest,
        fromSide: SourceSide?,
    ) = testRuns.run(request, fromSide)

    override fun showNotice(
        text: String,
        actions: List<TestRunAction>,
        fromSide: SourceSide?,
    ): () -> Unit {
        testRuns.showNotice(text, actions, fromSide)
        return testRuns.noticeRemover()
    }

    override fun askToSaveUnder(
        root: Path,
        verb: String,
    ) = testRuns.askToSaveUnder(root, verb)
}

/**
 * Starts Python test and script runs from a file, a folder or one of the scan's runnables (ADR 0218): the gutter's ▶,
 * the editor's context menu and the explorer call it. One per IDE window; FX thread.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class PythonTestLauncher internal constructor(
    private val launches: PythonLaunches,
    private val targets: PythonLaunchTargets,
) {
    @Autowired
    constructor(tests: PythonTests, testRuns: TestRuns) : this(WindowLaunches(tests), WindowTargets(testRuns))

    /** Runs the tests of [path], a test file or a folder; the Tests tab opens on the other side than [fromSide]. */
    fun launch(
        path: Path,
        fromSide: SourceSide?,
    ): Unit = launchPath(path, fromSide, solved = {})

    /** Runs [runnable] of [file]: tests in the Tests tab, a main block in a terminal. */
    fun launch(
        file: Path,
        runnable: PythonRunnable,
        fromSide: SourceSide?,
    ): Unit = launchRunnable(file, runnable, fromSide, solved = {})

    private fun launchPath(
        path: Path,
        fromSide: SourceSide?,
        solved: () -> Unit,
    ): Unit =
        launches.launchFor(path) { launch ->
            show(launch, fromSide, solved) { next -> launchPath(path, fromSide, next) }
        }

    private fun launchRunnable(
        file: Path,
        runnable: PythonRunnable,
        fromSide: SourceSide?,
        solved: () -> Unit,
    ): Unit =
        launches.launchFor(file, runnable) { launch ->
            show(launch, fromSide, solved) { next -> launchRunnable(file, runnable, fromSide, next) }
        }

    /**
     * Shows [launch]: a run in the Tests tab, a script in a terminal after asking about the unsaved files, or a problem
     * as the Tests tab's notice, whose links run their command in a terminal or launch [again]. [solved] removes the
     * notice whose link led here, if one did: called once a script reached its terminal (a run in the Tests tab
     * replaces the notice by itself).
     */
    private fun show(
        launch: PythonLaunch,
        fromSide: SourceSide?,
        solved: () -> Unit,
        again: (solved: () -> Unit) -> Unit,
    ) {
        when (launch) {
            is PythonLaunch.Tests -> {
                targets.run(launch.request, fromSide)
            }

            is PythonLaunch.Terminal -> {
                // python runs the saved files: asked as a test run asks ("Save and Run", "Run Saved Version", Cancel).
                if (targets.askToSaveUnder(launch.folder, RUN_VERB)) {
                    launches.runInTerminal(launch.folder, launch.name, launch.commandLine)
                    solved()
                }
            }

            is PythonLaunch.Problem -> {
                // Known once the notice shows; its links are clicked later.
                lateinit var remove: () -> Unit
                val actions = launch.actions.map { action(it) { again(remove) } }
                remove = targets.showNotice(launch.text, actions, fromSide)
            }
        }
    }

    private fun action(
        action: PythonProblemAction,
        again: () -> Unit,
    ): TestRunAction =
        when (action) {
            is PythonProblemAction.RunCommand -> {
                TestRunAction(action.label) {
                    launches.runInTerminal(action.folder, action.tab, action.commandLine)
                }
            }

            PythonProblemAction.Retry -> {
                TestRunAction("Retry", again)
            }

            is PythonProblemAction.UsePython3 -> {
                TestRunAction("Use python3") {
                    launches.usePython3(action.root)
                    again()
                }
            }
        }
}
