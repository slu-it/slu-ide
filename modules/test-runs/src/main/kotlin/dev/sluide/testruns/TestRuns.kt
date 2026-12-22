package dev.sluide.testruns

import dev.sluide.backgroundtasks.BackgroundTask
import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.area.EditorTab
import dev.sluide.testruns.process.OutputPipe
import dev.sluide.testruns.process.ReportFile
import dev.sluide.testruns.process.TestProcess
import dev.sluide.testruns.process.startTestProcess
import dev.sluide.testruns.ui.TestsTab
import dev.sluide.testruns.ui.TestsView
import javafx.application.Platform
import javafx.beans.property.ReadOnlyBooleanProperty
import javafx.beans.property.ReadOnlyBooleanWrapper
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.stage.Window
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** A link of a notice in the Tests tab ([TestRuns.showNotice]): its [label] and what a click does. */
class TestRunAction(
    val label: String,
    val perform: () -> Unit,
)

/** What [TestRuns.showNotice] shows above the results: a [text] and its [actions]. */
internal class TestRunNotice(
    val text: String,
    val actions: List<TestRunAction>,
)

/** The answer to the question about unsaved files before a run. */
enum class UnsavedAnswer { SAVE, USE_SAVED, CANCEL }

/**
 * The test runs of one window (ADR 0217): one at a time, each a command in the user's login shell whose output a
 * language's [TestOutputParser] reads into the [state] that the Tests tab shows. Asks about unsaved files and before
 * stopping a running run, opens the tab ([openTab]), shows a background task row while it runs (✕ stops) and stops
 * the run when the window closes. JavaFX thread.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class TestRuns internal constructor(
    private val backgroundTasks: BackgroundTasks,
    /** Thoreau's environment, to which a run adds its request's. */
    private val environment: Map<String, String>,
) : AutoCloseable {
    @Autowired
    constructor(backgroundTasks: BackgroundTasks) : this(backgroundTasks, System.getenv())

    /** Starts a run's command; tests put a fake in its place. */
    internal var startProcess: (commandLine: String, folder: Path, environment: Map<String, String>) -> TestProcess =
        { commandLine, folder, environment -> startTestProcess(commandLine, folder, environment) }

    /** Runs a step on the JavaFX thread; tests run it on theirs. */
    internal var dispatch: (Runnable) -> Unit = Platform::runLater

    /**
     * Starts the threads that read a run's output and wait for its end: platform threads, since pty4j reads in a native
     * call, which would pin a virtual thread's carrier for the whole run.
     */
    internal var startThread: (
        name: String,
        task: Runnable,
    ) -> Unit = { name, task ->
        NamedThreads.single(name).apply {
            execute(task)
            shutdown()
        }
    }

    /** Gives nanoseconds, for a run's time. */
    internal var clock: () -> Long = System::nanoTime

    /** How long the output may stay open after the process ended ([OutputPipe]). */
    internal var drainGrace: Duration = 2.seconds

    /** Where the runs' report files are created, each in a folder of its own ([ReportFile]). */
    internal var reportParent: Path = Path.of(System.getProperty("java.io.tmpdir"))

    /** How often a run's report file is read on. */
    internal var reportInterval: Duration = 50.milliseconds

    /** The unsaved files under a folder; set by the window. Unset: none. */
    var unsavedUnder: (Path) -> List<Path> = { emptyList() }

    /** Saves the files; `false` if one could not be saved (the window shows why). Set by the window; unset: `false`. */
    var save: (List<Path>) -> Boolean = { false }

    /**
     * Opens the Tests tab beside the editor of [fromSide][SourceSide] or selects it where it is, without taking the
     * focus; set by the window.
     */
    var openTab: (fromSide: SourceSide?) -> Unit = {}

    /** Opens a file at a 1-based line and focuses its editor, for the Tests tab's links; set by the window. */
    var openFile: (file: Path, line: Int) -> Unit = { _, _ -> }

    /** The window that owns the questions; set by the window. */
    var dialogOwner: () -> Window? = { null }

    /** Asks [question] about [files] unsaved files; [verb] names the run in the answers. Tests replace it. */
    var askUnsaved: (question: String, verb: String, files: Int) -> UnsavedAnswer = { question, verb, files ->
        unsavedAnswer(unsavedAlert(question, verb, files, dialogOwner()).showAndWait().orElse(null))
    }

    /** Asks [question]: whether to stop the running run for the next one. Tests replace it. */
    var confirmStop: (question: String) -> Boolean = { question ->
        stopAnswer(stopAlert(question, dialogOwner()).showAndWait().orElse(null))
    }

    private val stateWrapper = ReadOnlyObjectWrapper(TestRunState(""))

    /** The last run's state, an empty one before the first run and after [clear]. */
    val state: ReadOnlyObjectProperty<TestRunState> = stateWrapper.readOnlyProperty

    private val runningWrapper = ReadOnlyBooleanWrapper()

    /** Whether a run's process is running. */
    val running: ReadOnlyBooleanProperty = runningWrapper.readOnlyProperty

    private val rerunEnabledWrapper = ReadOnlyBooleanWrapper()

    /** Whether [rerun] has a run to repeat. */
    val rerunEnabled: ReadOnlyBooleanProperty = rerunEnabledWrapper.readOnlyProperty

    private val rerunFailedEnabledWrapper = ReadOnlyBooleanWrapper()

    /** Whether [rerunFailed] can run the failed tests of the last run. */
    val rerunFailedEnabled: ReadOnlyBooleanProperty = rerunFailedEnabledWrapper.readOnlyProperty

    private val noticeWrapper = ReadOnlyObjectWrapper<TestRunNotice?>(null)

    /** The notice the Tests tab shows above the results, `null` for none. */
    internal val notice: ReadOnlyObjectProperty<TestRunNotice?> = noticeWrapper.readOnlyProperty

    /** The open Tests tab, if any. */
    private var tab: EditorTab? = null

    private var last: TestRunRequest? = null
    private var current: Run? = null

    /** The [current] run and those stopped for a later one whose process has not ended yet. */
    private val unended = mutableSetOf<Run>()
    private var closed = false

    /**
     * Runs [request]: asks about its unsaved files, then before stopping a running run (not one being stopped), then
     * opens the Tests tab ([openTab] with [fromSide]) and starts it. Nothing happens if a question is cancelled or
     * saving fails.
     */
    fun run(
        request: TestRunRequest,
        fromSide: SourceSide?,
    ) {
        if (closed) return
        if (!askToSaveUnder(request.unsavedRoot, request.verb)) return
        // A run being stopped already (Stop, the closed tab) ends on its own, after this one started.
        current?.takeUnless { it.stopped }?.let { running ->
            if (!confirmStop(stopQuestion(running.request.label, request.label))) return
            running.stop()
        }
        openTab(fromSide)
        start(request)
    }

    /**
     * Asks about the unsaved files under [root] before something of the window runs there, as a run does: [verb] names
     * it in the answers ("Save and Run", "Run Saved Version", Cancel). `true` to go on: nothing unsaved, saved, or the
     * saved versions; `false` if cancelled or saving failed. FX thread.
     */
    fun askToSaveUnder(
        root: Path,
        verb: String,
    ): Boolean {
        val unsaved = unsavedUnder(root)
        if (unsaved.isEmpty()) return true
        return when (askUnsaved(unsavedQuestion(unsaved, root), verb, unsaved.size)) {
            UnsavedAnswer.SAVE -> save(unsaved)
            UnsavedAnswer.USE_SAVED -> true
            UnsavedAnswer.CANCEL -> false
        }
    }

    /**
     * The window's Tests tab: the open one, or a new one if none is open. The window opens or selects it from
     * [openTab]; closing it stops a running run (after asking) and forgets the results.
     */
    fun createTab(): EditorTab = tab ?: TestsTab(TestsView(this), this) { tab = null }.also { tab = it }

    /**
     * Opens the Tests tab ([openTab] with [fromSide]) with [text] and a link per action above the results, e.g. why
     * nothing could run ("Cargo is off until the folder is trusted." with Review…). The next run that starts, the next
     * notice, [noticeRemover]'s call and [clear] replace it; a running run goes on.
     */
    fun showNotice(
        text: String,
        actions: List<TestRunAction>,
        fromSide: SourceSide?,
    ) {
        noticeWrapper.set(TestRunNotice(text, actions))
        openTab(fromSide)
    }

    /**
     * A call that removes the notice showing now, if it still shows then, and no other: for an action of that notice,
     * once what it led to is done and no run replaces the notice.
     */
    fun noticeRemover(): () -> Unit {
        val shown = noticeWrapper.get()
        return { if (noticeWrapper.get() === shown) noticeWrapper.set(null) }
    }

    /** Runs the last run's request again, with a new parser. */
    fun rerun() {
        last?.let { run(it, null) }
    }

    /** Runs only the failed tests of the last run, through its request's `rerunFailed`. */
    fun rerunFailed() {
        val failedRequest = last?.rerunFailed ?: return
        val failed = state.get().failedTests()
        if (failed.isNotEmpty()) run(failedRequest(failed), null)
    }

    /** Stops the running run; its status becomes Stopped once the process ended. */
    fun stop() {
        current?.stop()
    }

    /** The Tests tab closed: forgets the results and the last request. A running run goes on; the tab asks first. */
    fun clear() {
        last = null
        noticeWrapper.set(null)
        show(TestRunState(""))
    }

    /** Why closing the Tests tab or the window should be confirmed now; `null` while nothing runs. */
    fun closeWarning(): String? = current?.let { "Tests are still running." }

    /** The window closes: stops a running run; later runs do nothing. */
    override fun close() {
        closed = true
        stop()
        // The app may quit before the processes ended.
        unended.forEach { it.deleteReport() }
    }

    private fun start(request: TestRunRequest) {
        noticeWrapper.set(null)
        last = request
        val run = Run(request, TestRunState(request.label, clock, request = request).apply { started() })
        current = run
        unended += run
        runningWrapper.set(true)
        show(run.state)
        val process =
            try {
                startProcess(
                    request.commandLine,
                    request.folder,
                    environment + request.environment + run.createReport(),
                )
            } catch (e: Exception) {
                // Not only an IOException: pty4j's native library may fail to load, and the run would stay running.
                return run.couldNotStart(e.message ?: e.toString())
            }
        run.process = process
        run.followReport()
        OutputPipe(process, dispatch, startThread, drainGrace, run::lines, run::finishReport, run::ended).start()
    }

    /** Shows [shown] and keeps Rerun and Rerun Failed enabled as it and the last request allow. */
    private fun show(shown: TestRunState) {
        stateWrapper.set(shown)
        shown.failed.addListener { _ -> updateEnabled() }
        updateEnabled()
    }

    private fun updateEnabled() {
        val request = last
        rerunEnabledWrapper.set(request != null)
        rerunFailedEnabledWrapper.set(request?.rerunFailed != null && state.get().failed.get() > 0)
    }

    /** One run: its [state], its parser and its background task row. */
    private inner class Run(
        val request: TestRunRequest,
        val state: TestRunState,
    ) {
        private val parser = request.parser()
        private val row: BackgroundTask = backgroundTasks.start("Tests: ${request.label}") { stop() }
        private var report: ReportFile? = null
        var process: TestProcess? = null
        var stopped = false
            private set

        fun stop() {
            stopped = true
            process?.stop()
        }

        /** Creates the report file if the request wants one; the variable that names it. */
        fun createReport(): Map<String, String> {
            val variable = request.reportVariable ?: return emptyMap()
            val created = ReportFile.createIn(reportParent).also { report = it }
            return mapOf(variable to created.file.toString())
        }

        fun followReport() {
            report?.follow(reportInterval, startThread, dispatch) { lines ->
                state.update(emptyList(), lines.flatMap(parser::report).map(TestEvent::withoutEscapes))
            }
        }

        /** Reads the report to its end and removes it; off the JavaFX thread, once the process ended. */
        fun finishReport() {
            report?.readToEnd()
            deleteReport()
        }

        fun deleteReport() {
            report?.delete()
        }

        fun lines(lines: List<String>) = state.update(lines, lines.flatMap(parser::line))

        fun ended(exitCode: Int) {
            state.update(emptyList(), parser.ended(exitCode).map(TestEvent::withoutEscapes))
            state.ended(exitCode, stopped)
            row.close()
            done()
        }

        fun couldNotStart(message: String) {
            deleteReport()
            state.couldNotStart(message)
            row.failed(message)
            done()
        }

        private fun done() {
            unended -= this
            // A run stopped for the next one ends after that one started.
            if (current !== this) return
            current = null
            runningWrapper.set(false)
        }
    }
}

/** Asked before a run while [files] under [root] are unsaved. */
internal fun unsavedQuestion(
    files: List<Path>,
    root: Path,
): String =
    if (files.size == 1) {
        "${files.single().fileName} has unsaved changes."
    } else {
        "${files.size} files in ${root.fileName ?: root} have unsaved changes."
    }

/** Asked before a run while another one runs. */
internal fun stopQuestion(
    running: String,
    next: String,
): String = "$running is still running. Stop it and run $next?"
