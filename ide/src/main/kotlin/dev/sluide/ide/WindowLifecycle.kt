package dev.sluide.ide

import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.simple.IgnoreRuleEffects
import dev.sluide.fileexplorer.FileExplorerView
import dev.sluide.git.GitStatusService
import dev.sluide.httpclient.HttpClientSession
import dev.sluide.ide.explorer.WindowExplorer
import dev.sluide.ide.git.WindowGitLog
import dev.sluide.ide.git.gitStatusChanged
import dev.sluide.ide.scratches.WindowScratches
import dev.sluide.ide.todos.WindowTodos
import dev.sluide.ide.trust.WindowTrust
import dev.sluide.projects.RecentProjects
import dev.sluide.projecttrust.ProjectTrust
import javafx.scene.control.SplitPane
import javafx.stage.Stage
import java.nio.file.Path

/**
 * How the window follows its folder, git status and trust, and what closing it asks: the subscriptions that [wire]
 * installs when the window is shown. Used on the JavaFX thread.
 */
internal class WindowLifecycle(
    private val projectService: ProjectService,
    private val fileExplorer: FileExplorerView,
    private val editorArea: EditorArea,
    private val gitStatus: GitStatusService,
    private val httpSession: HttpClientSession,
    private val projectTrust: ProjectTrust,
    private val recentProjects: RecentProjects,
    private val ignoreRuleEffects: IgnoreRuleEffects,
    private val gitLog: WindowGitLog,
    private val trust: WindowTrust,
    private val explorer: WindowExplorer,
    private val todos: WindowTodos,
    private val scratches: WindowScratches,
    private val databaseWarnings: () -> List<String>,
    private val confirmCloseWindow: (Stage, List<String>) -> Boolean,
    private val disconnectDatabases: () -> Unit,
) {
    private val folder: Path? get() = projectService.projectFolder.get()

    /** Installs the subscriptions for the window shown on [stage]; [split] holds the git log's place. */
    fun wire(
        stage: Stage,
        split: SplitPane,
    ) {
        gitStatus.snapshot.subscribe { snapshot ->
            stage.title = windowTitle(folder, snapshot.head)
            fileExplorer.gitStatusChanged()
            editorArea.refreshDiffs()
            httpSession.gitStatusChanged()
            ignoreRuleEffects.changed()
            gitLog.workingTreeChanged() // The Commit tab and the review windows follow the status (ADRs 0048, 0168).
        }

        // Git runs only while the folder's trust allows it (ADR 0053), after its checks or the user's decision.
        projectTrust.state.subscribe { state ->
            gitLog.followTrust()
            trust.follow(stage, state)
        }
        trust.attach(stage)

        gitLog.wire(stage)

        // A window gets its folder once (ADR 0014); other folders open in new windows.
        projectService.projectFolder.subscribe { folder ->
            // The scratches below the project, only once there is one (ADR 0066).
            fileExplorer.open(folder, if (folder != null) scratches.roots() else emptyList())
            // Tools run only what a trusted folder defines; git's status waits for the checks (ADR 0053).
            projectTrust.open(folder)
            gitStatus.open(folder)
            gitLog.show(split, gitStatus.active)
            gitLog.followTrust()
            // Setting the explorer's divider may move the TODO panel's, so that is set again after it.
            explorer.fitStart(afterFit = todos::fit)
            todos.open(folder)
            stage.title = windowTitle(folder, gitStatus.snapshot.get().head)
            // Every opened folder is remembered for the project picker: chosen there, with Open Folder… or given on
            // the command line (ADR 0034).
            folder?.let { recentProjects.opened(it) }
        }

        // Closing the window first asks to save its unsaved files, then, as it ends its terminals and commands and
        // disconnects its databases, asks once, listing all of them. Quitting on macOS (Cmd+Q) asks every window to
        // close the same way.
        stage.setOnCloseRequest { event ->
            if (!editorArea.confirmCloseAll()) {
                event.consume()
                return@setOnCloseRequest
            }
            val warnings = editorArea.tabs.mapNotNull { it.closeWarning } + databaseWarnings()
            if (warnings.isNotEmpty() && !confirmCloseWindow(stage, warnings)) {
                event.consume()
                return@setOnCloseRequest
            }
            disconnectDatabases()
        }
    }
}
