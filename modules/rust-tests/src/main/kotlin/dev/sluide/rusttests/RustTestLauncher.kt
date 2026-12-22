package dev.sluide.rusttests

import dev.sluide.cargo.view.CargoViews
import dev.sluide.rustcommon.INSTALL_RUST_TAB
import dev.sluide.rustcommon.RUSTUP_INSTALL_COMMAND
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRunAction
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testruns.TestRuns
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path

/** The launches [RustTestLauncher] maps: [RustTests]' in the window, a fake in tests. */
internal interface Launches {
    /** The window's project folder, null while none is open. */
    fun projectFolder(): Path?

    fun launchFor(
        path: Path,
        reload: Boolean,
        done: (RustTestLaunch) -> Unit,
    )

    fun launchFor(
        file: Path,
        runnable: RustRunnable,
        reload: Boolean,
        done: (RustTestLaunch) -> Unit,
    )
}

/** The verb of a binary's run in the unsaved files' question. */
private const val RUN_VERB = "Run"

/** Where a launch goes in the window: the Tests tab, a terminal, the Cargo trust and toolchain. Tests fake it. */
internal interface LaunchTargets {
    fun run(
        request: TestRunRequest,
        fromSide: SourceSide?,
    )

    fun showNotice(
        text: String,
        actions: List<TestRunAction>,
        fromSide: SourceSide?,
    )

    fun runInTerminal(
        folder: Path,
        name: String,
        command: String,
    )

    fun clearNotice()

    /** Asks about the unsaved files under [root] before [verb] runs there; `true` to go on (`TestRuns.askToSaveUnder`). */
    fun askToSaveUnder(
        root: Path,
        verb: String,
    ): Boolean

    fun reviewTrust()

    fun forgetToolchain()
}

/**
 * Starts Rust test runs from a file, a folder or one of rust-analyzer's runnables (ADR 0217): the gutter's ▶, the editor's
 * context menu and the explorer call it. One per IDE window; FX thread.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class RustTestLauncher internal constructor(
    private val launches: Launches,
    private val targets: LaunchTargets,
    /** Where Install Rust… runs without a folder (the project closed before the answer), as rustup needs none. */
    private val home: Path = Path.of(System.getProperty("user.home")),
) {
    @Autowired
    constructor(tests: RustTests, testRuns: TestRuns, views: CargoViews) : this(
        object : Launches {
            override fun projectFolder() = tests.projectFolder()

            override fun launchFor(
                path: Path,
                reload: Boolean,
                done: (RustTestLaunch) -> Unit,
            ) = tests.launchFor(path, reload, done)

            override fun launchFor(
                file: Path,
                runnable: RustRunnable,
                reload: Boolean,
                done: (RustTestLaunch) -> Unit,
            ) = tests.launchFor(file, runnable, reload, done)
        },
        object : LaunchTargets {
            override fun run(
                request: TestRunRequest,
                fromSide: SourceSide?,
            ) = testRuns.run(request, fromSide)

            override fun showNotice(
                text: String,
                actions: List<TestRunAction>,
                fromSide: SourceSide?,
            ) = testRuns.showNotice(text, actions, fromSide)

            override fun runInTerminal(
                folder: Path,
                name: String,
                command: String,
            ) = views.runInTerminal(folder, name, command)

            override fun clearNotice() = testRuns.clearNotice()

            override fun askToSaveUnder(
                root: Path,
                verb: String,
            ) = testRuns.askToSaveUnder(root, verb)

            override fun reviewTrust() = views.reviewTrust()

            override fun forgetToolchain() = views.session.forgetToolchain()
        },
    )

    /** Runs the tests of [path], a `.rs` file or a folder; the Tests tab opens on the other side than [fromSide]. */
    fun launch(
        path: Path,
        fromSide: SourceSide?,
    ) = launch(path, fromSide, reload = false)

    private fun launch(
        path: Path,
        fromSide: SourceSide?,
        reload: Boolean,
    ): Unit =
        launches.launchFor(path, reload) { launch ->
            show(launch, fromSide, launches.projectFolder()) { again -> launch(path, fromSide, again) }
        }

    /** Runs [runnable] of [file]: tests in the Tests tab, a binary in a terminal. */
    fun launch(
        file: Path,
        runnable: RustRunnable,
        fromSide: SourceSide?,
    ) = launch(file, runnable, fromSide, reload = false)

    private fun launch(
        file: Path,
        runnable: RustRunnable,
        fromSide: SourceSide?,
        reload: Boolean,
    ): Unit =
        launches.launchFor(file, runnable, reload) { launch ->
            show(launch, fromSide, runnable.workspaceRoot) { again -> launch(file, runnable, fromSide, again) }
        }

    /**
     * Shows [launch]: a run in the Tests tab, a command in a terminal after asking about the unsaved files (which also
     * removes an earlier notice), or a problem as the Tests tab's notice, whose Install Rust… opens its terminal in [folder] (the project's or the
     * runnable's workspace; [home] once the project closed before the answer, as the Cargo view's always runs) and
     * whose Retry launches [again], after a new look for cargo ([ProblemAction.RETRY]) or loading the workspace again
     * first ([ProblemAction.RELOAD]).
     */
    private fun show(
        launch: RustTestLaunch,
        fromSide: SourceSide?,
        folder: Path?,
        again: (reload: Boolean) -> Unit,
    ) {
        when (launch) {
            is RustTestLaunch.Tests -> {
                targets.run(launch.request, fromSide)
            }

            is RustTestLaunch.Terminal -> {
                // cargo builds the saved files: asked as a test run asks ("Save and Run", "Run Saved Version", Cancel).
                if (targets.askToSaveUnder(launch.folder, RUN_VERB)) {
                    targets.runInTerminal(launch.folder, launch.name, launch.commandLine)
                    targets.clearNotice()
                }
            }

            is RustTestLaunch.Problem -> {
                targets.showNotice(launch.text, launch.actions.map { action(it, folder, again) }, fromSide)
            }
        }
    }

    private fun action(
        action: ProblemAction,
        folder: Path?,
        again: (reload: Boolean) -> Unit,
    ): TestRunAction =
        when (action) {
            ProblemAction.REVIEW_TRUST -> {
                TestRunAction("Review…") { targets.reviewTrust() }
            }

            ProblemAction.INSTALL_RUST -> {
                TestRunAction("Install Rust…") {
                    targets.runInTerminal(folder ?: home, INSTALL_RUST_TAB, RUSTUP_INSTALL_COMMAND)
                }
            }

            ProblemAction.RETRY -> {
                TestRunAction("Retry") {
                    targets.forgetToolchain()
                    again(false)
                }
            }

            ProblemAction.RELOAD -> {
                TestRunAction("Retry") { again(true) }
            }
        }
}
