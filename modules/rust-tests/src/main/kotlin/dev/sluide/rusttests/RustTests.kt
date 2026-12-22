package dev.sluide.rusttests

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.cargo.model.CargoCommands
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.session.CargoLoad
import dev.sluide.cargo.view.CargoViews
import dev.sluide.rustcommon.CARGO_TOML
import dev.sluide.rustcommon.CargoCoverage
import dev.sluide.rustcommon.CargoRoots
import dev.sluide.rustcommon.isRustSource
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestRuns
import dev.sluide.testruns.WindowForm
import javafx.application.Platform
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor

/** What [RustTests] needs of the window's `CargoSession`; tests put a fake in its place. */
internal interface CargoStates {
    fun state(root: Path): CargoLoad

    fun load(root: Path)

    fun onChange(listener: () -> Unit): AutoCloseable
}

/**
 * Running Rust tests (ADR 0217): what a file, a folder or one of rust-analyzer's runnables runs, as a [RustTestLaunch]
 * that the window maps to the Tests tab, a terminal or a note. One per IDE window; every method on the JavaFX thread.
 *
 * The packages come from `CargoSession`: a launch asks for the workspace root's state, starts a load when there is
 * none or it is stale, and waits for the session's change notifications (it subscribes for that wait only). Roots and
 * files are looked up on an executor of their own, never on the FX thread.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class RustTests internal constructor(
    private val states: CargoStates,
    /** The cargo to run: an absolute path, or null for the login shell's. */
    private val cargoPath: () -> String?,
    /** Opens a file at a 1-based line (`TestRuns.openFile`). */
    private val openFile: (file: Path, line: Int) -> Unit,
) {
    @Autowired
    constructor(views: CargoViews, testRuns: TestRuns) : this(
        object : CargoStates {
            override fun state(root: Path) = views.session.state(root)

            override fun load(root: Path) = views.session.load(root)

            override fun onChange(listener: () -> Unit) = views.session.onChange(listener)
        },
        { views.cargoPath },
        { file, line -> testRuns.openFile(file, line) },
    )

    /**
     * The window's project folder; set by the window. Unset: nothing applies and every launch is a problem.
     */
    var projectFolder: () -> Path? = { null }

    /**
     * The side of the editor area whose tab shows a file, for runs started from an editor (the gutter's ▶, its context
     * menu): the Tests tab opens on the other side. Set by the window; null (the right side) when unknown.
     */
    var sideOf: (Path) -> SourceSide? = { null }

    /** Where roots are looked up and sources read; tests run it at once. */
    internal var lookups: Executor = NamedThreads.single("Rust tests")

    /** Runs a step on the JavaFX thread; tests collect them. */
    internal var dispatch: (Runnable) -> Unit = Platform::runLater

    /**
     * Whether "Run Tests" is offered on [path]: a `.rs` file or a folder inside the project, with a `Cargo.toml` in it or
     * above it (up to the project folder), whose Cargo root is inside what the trust check covers (not below a hidden,
     * `target`, `build` … folder on the way to the root). File stats only, no reads.
     */
    fun appliesTo(path: Path): Boolean {
        val project = (projectFolder() ?: return false).toAbsolutePath().normalize()
        val p = path.toAbsolutePath().normalize()
        val directory = Files.isDirectory(p)
        if (!directory &&
            !(Files.isRegularFile(p) && isRustSource(p))
        ) {
            return false
        }
        // A file has no Cargo.toml in it, so the walk up may start at the path itself.
        val root =
            generateSequence(p) { it.parent }
                .takeWhile { it.startsWith(project) }
                .firstOrNull { Files.isRegularFile(it.resolve(CARGO_TOML)) } ?: return false
        return CargoCoverage.covers(root, project)
    }

    /**
     * Runs the tests of [path], a `.rs` file or a folder: what the path mapping says ([RustTestScopes]). [done] gets the
     * launch on the FX thread, exactly once.
     */
    fun launchFor(
        path: Path,
        reload: Boolean = false,
        done: (RustTestLaunch) -> Unit,
    ) {
        val project = projectFolder()
        if (project == null) {
            dispatch { done(RustTestLaunch.Problem("No project folder is open.", emptyList())) }
            return
        }
        lookups.execute {
            val place = lookUp(path, project)
            dispatch {
                if (place == null) {
                    done(noTests())
                } else {
                    whenLoaded(place.root, reload) { outcome ->
                        done(
                            when (outcome) {
                                is Outcome.Problem -> outcome.problem
                                is Outcome.Ready -> launchOf(outcome.workspace, place)
                            },
                        )
                    }
                }
            }
        }
    }

    /**
     * Runs [runnable] of the editor's [file]: tests and benchmarks for the Tests tab, a binary in a terminal. The
     * runnable names its workspace root, which the window's rust-analyzer found, perhaps as a real path: the window's form
     * of it is found through the editor's [file] ([WindowForm.forRoot]), on the lookup executor. [done] as above.
     */
    fun launchFor(
        file: Path,
        runnable: RustRunnable,
        reload: Boolean = false,
        done: (RustTestLaunch) -> Unit,
    ) {
        val command = RustTestCommand.forRunnable(runnable)
        lookups.execute {
            // rust-analyzer may name the root by its real path; the window knows it as the editor's file does.
            val form = WindowForm.forRoot(runnable.workspaceRoot, file)
            val root = form.window
            dispatch {
                if (command == null) {
                    done(terminalOf(runnable, root))
                } else {
                    whenLoaded(root, reload) { outcome ->
                        done(
                            when (outcome) {
                                is Outcome.Problem -> {
                                    outcome.problem
                                }

                                is Outcome.Ready -> {
                                    RustTestLaunch.Tests(requests(outcome.workspace, root).request(command))
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun terminalOf(
        runnable: RustRunnable,
        root: Path,
    ): RustTestLaunch.Terminal {
        val arguments =
            runnable.cargoArgs +
                if (runnable.executableArgs.isEmpty()) emptyList() else listOf("--") + runnable.executableArgs
        return RustTestLaunch.Terminal(root, "Run ${runnable.name}", CargoCommands.commandLine(cargoPath(), arguments))
    }

    /** Where a path is: its workspace root as the session knows roots, its real path and whether it is a folder. */
    private class Place(
        /** The workspace root as the window names it. */
        val root: Path,
        val real: Path,
        val directory: Boolean,
    )

    private fun lookUp(
        path: Path,
        project: Path,
    ): Place? {
        val given = path.toAbsolutePath().normalize()
        val directory = Files.isDirectory(given)
        // packageRoot starts at the folder of what it is given: a folder's own manifest counts, a file has none inside.
        val packageRoot = CargoRoots.packageRoot(given.resolve(CARGO_TOML), project) ?: return null
        val real = WindowForm.realOf(given)
        return Place(CargoRoots.workspaceRoot(packageRoot, project), real, directory)
    }

    private fun launchOf(
        workspace: CargoWorkspace,
        place: Place,
    ): RustTestLaunch {
        val scope = RustTestScopes.scopeFor(workspace, place.real, place.directory) ?: return noTests()
        return RustTestLaunch.Tests(requests(workspace, place.root).request(RustTestCommand.forScope(scope)))
    }

    private fun noTests() = RustTestLaunch.Problem("No tests here.", emptyList())

    /** [root] is the workspace's root as the window names it: the workspace itself has the real paths cargo printed. */
    private fun requests(
        workspace: CargoWorkspace,
        root: Path,
    ): RustTestRequests {
        val form = WindowForm(root, workspace.root.normalize())
        val navigator = RustTestNavigator(workspace)
        return RustTestRequests(workspace, form, cargoPath()) { id -> open(navigator, form, id) }
    }

    /** Reads the source off the FX thread, then opens it on it. */
    private fun open(
        navigator: RustTestNavigator,
        form: WindowForm,
        id: TestId,
    ) {
        lookups.execute {
            val location = navigator.locate(id) ?: return@execute
            dispatch { openFile(form.of(location.file), location.line) }
        }
    }

    private sealed interface Outcome {
        class Ready(
            val workspace: CargoWorkspace,
        ) : Outcome

        class Problem(
            val problem: RustTestLaunch.Problem,
        ) : Outcome
    }

    /**
     * Calls [then] once, on the FX thread, with the workspace of [root] when it is loaded (loading it when it is not
     * loaded or stale, once) or with the problem that keeps it from loading. Listens to the session's changes while it
     * waits and no longer afterwards.
     */
    private fun whenLoaded(
        root: Path,
        reload: Boolean,
        then: (Outcome) -> Unit,
    ) {
        LoadWait(root, then).apply { if (reload) request() }.evaluate()
    }

    private inner class LoadWait(
        private val root: Path,
        private val then: (Outcome) -> Unit,
    ) {
        private var finished = false
        private var requested = false
        private val subscription = states.onChange { dispatch { evaluate() } }

        fun evaluate() {
            if (finished) return
            when (val state = states.state(root)) {
                is CargoLoad.Loaded -> if (state.stale && !requested) request() else ready(state.workspace)
                CargoLoad.NotLoaded -> if (requested) stopped() else request()
                CargoLoad.Loading -> Unit
                CargoLoad.Untrusted -> problem("Cargo is off until the folder is trusted.", ProblemAction.REVIEW_TRUST)
                CargoLoad.NoToolchain -> problem("No cargo found.", ProblemAction.INSTALL_RUST, ProblemAction.RETRY)
                is CargoLoad.Failed -> problem("Could not load the packages: ${state.message}", ProblemAction.RELOAD)
                CargoLoad.OutsideCoverage -> problem("This Cargo project is outside what the trust check covers.")
            }
        }

        fun request() {
            requested = true
            states.load(root)
        }

        private fun stopped() = problem("Could not load the packages: the load was stopped", ProblemAction.RELOAD)

        private fun ready(workspace: CargoWorkspace) = finish(Outcome.Ready(workspace))

        private fun problem(
            text: String,
            vararg actions: ProblemAction,
        ) = finish(Outcome.Problem(RustTestLaunch.Problem(text, actions.toList())))

        private fun finish(outcome: Outcome) {
            finished = true
            subscription.close()
            then(outcome)
        }
    }
}
