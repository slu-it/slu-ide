package dev.sluide.gradle.view

import dev.sluide.commandruns.ArgumentHistory
import dev.sluide.commandruns.CommandRunner
import dev.sluide.commandruns.RunPane
import dev.sluide.commandruns.stopQuestion
import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.EditableFileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.SourceSplit
import dev.sluide.editors.core.SplitMode
import dev.sluide.editors.core.TextEditableView
import dev.sluide.editors.core.TextRange
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.ViewActivity
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.gradle.GradleSession
import dev.sluide.gradle.detect.GradleCommand
import dev.sluide.gradle.detect.GradleInstallation
import dev.sluide.gradle.trust.GradleTrustCheck
import javafx.application.Platform
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.beans.value.ObservableValue
import javafx.geometry.Orientation
import javafx.scene.Node
import javafx.scene.control.Alert
import javafx.scene.control.ButtonType
import javafx.scene.control.SplitPane
import javafx.scene.layout.BorderPane
import javafx.scene.layout.Region
import javafx.scene.text.Font
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The view of `build.gradle` and `build.gradle.kts` (ADR 0085): the file's [editor] beside the build's tasks above the
 * terminal of their runs. Until Gradle is found (once the [host] gives the project folder and the window's
 * [GradleSession]) it looks like plain source; then the modes Source | Split | Gradle appear, in Split. The tasks
 * ([BuildTasks]) load once per build and window when the folder's trust allows Gradle, and again on Refresh.
 */
internal class GradleFileView(
    file: Path,
    private val editor: CodeEditor,
    private val stopGrace: Duration = 5.seconds,
) : EditableFileView by editor,
    TextEditableView {
    /** The file shown; it changes when the file is [moved]. */
    var file: Path = file.toAbsolutePath().normalize()
        private set

    val tasks = TaskTreePane()
    val runPane = RunPane("e.g. --info -x test", "The output of the tasks you run shows here.")

    private val gradlePane =
        SplitPane(tasks.node, runPane.node).apply {
            orientation = Orientation.VERTICAL
            setDividerPositions(0.5)
        }

    val split = SourceSplit(editor.node, gradlePane, "Gradle", "gradle-mode", SplitMode.SOURCE)

    /** Soft Wrap (ADR 0130) and the mode buttons, which stay hidden until Gradle is found. */
    val toolbar =
        WrappingToolbar().apply {
            styleClass += "gradle-toolbar"
            leading.setAll(ToolbarGroup(listOf(editor.softWrapButton)))
            // The buttons are hidden until Gradle is found; the group then takes no room (ADR 0207).
            trailing.setAll(split.modeGroup)
        }

    private val root =
        BorderPane(split.node).apply {
            styleClass += "gradle-view"
            top = toolbar
            stylesheets += checkNotNull(GradleFileView::class.java.getResource(CSS)).toExternalForm()
        }

    override val node: Node get() = root

    /**
     * Asked before a run stops the running one: whether to stop it. Shows a dialog owned by the view's window; tests
     * replace it.
     */
    var confirmStop: (running: GradleJob, next: GradleJob) -> Boolean = { running, next ->
        Alert(Alert.AlertType.CONFIRMATION, stopQuestion(running, next), ButtonType.OK, ButtonType.CANCEL)
            .apply {
                initOwner(root.scene?.window)
                title = "Gradle"
                headerText = null
            }.showAndWait()
            .orElse(ButtonType.CANCEL) == ButtonType.OK
    }

    private var session: GradleSession? = null
    var runner: CommandRunner<GradleJob>? = null
        private set
    private var buildTasks: BuildTasks? = null

    /** The arguments of the build file's runs (ADR 0091); `null` until the [runner] is. */
    private var history: ArgumentHistory? = null

    private val activityWrapper = ReadOnlyObjectWrapper(ViewActivity.NONE)
    private var disposed = false

    /** The Gradle found for the file; `null` while none is (yet). */
    val installation: GradleInstallation? get() = buildTasks?.installation

    init {
        // Soft Wrap (ADR 0130) shows with the source side only.
        editor.softWrapButton.visibleProperty().bind(split.mode.map { it != SplitMode.OTHER })
        editor.softWrapButton.managedProperty().bind(editor.softWrapButton.visibleProperty())
        (editor.node as? Region)?.minWidth = 0.0
        // The editor font the tab gives its content is for the source; the Gradle side uses the UI font.
        Font.getDefault().let { font ->
            val css = "-fx-font-family: \"${font.family}\"; -fx-font-size: ${font.size}px;"
            gradlePane.style = css
            toolbar.style = css
        }
        split.modeButtons.forEach {
            it.isVisible = false
            it.isManaged = false
        }
        tasks.onRun = ::runTasks
        tasks.onRefresh = { buildTasks?.detect(reload = true) }
        tasks.onReview = { session?.reviewTrust?.invoke() }
        runPane.rerun.setOnAction { (runner?.last as? GradleJob.Tasks)?.let { runTasks(it.arguments) } }
    }

    override val text: String get() = editor.text

    override val canReplaceText: Boolean get() = editor.canReplaceText

    override fun replaceText(text: String): Boolean = editor.replaceText(text)

    override val activity: ObservableValue<ViewActivity> get() = activityWrapper.readOnlyProperty

    override val closeWarning: String? get() = runner?.closeWarning(file.fileName.toString())

    /** Gives the editor the host too; the first host with a window session starts finding Gradle. */
    override var host: FileViewHost?
        get() = editor.host
        set(value) {
            editor.host = value
            val session = value?.windowService(GradleSession::class.java)
            if (session != null && this.session == null && !disposed) attach(session)
        }

    private fun attach(session: GradleSession) {
        this.session = session
        val history = ArgumentHistory(session.runSession.histories, { file }, { host?.projectFolder })
        this.history = history
        val runner =
            CommandRunner<GradleJob>(
                session.runSession,
                runPane,
                { file.parent },
                { running, next -> confirmStop(running, next) },
                rerunnable = { it is GradleJob.Tasks },
                history = history,
                grace = stopGrace,
            )
        this.runner = runner
        activityWrapper.bind(runner.activity)
        val buildTasks = BuildTasks(session, runner, tasks, { file }, { host?.projectFolder }, ::found)
        this.buildTasks = buildTasks
        // Not while the host is being set: the project folder may follow.
        Platform.runLater { buildTasks.detect(reload = false) }
    }

    /** Shows the modes, in Split the first time, once Gradle is found; plain source without one. */
    private fun found(installation: GradleInstallation?) {
        val before = split.modeButtons.first().isVisible
        split.modeButtons.forEach {
            it.isVisible = installation != null
            it.isManaged = installation != null
        }
        if (installation == null) {
            split.mode.set(SplitMode.SOURCE)
        } else if (!before) {
            split.mode.set(SplitMode.SPLIT)
        }
    }

    /** Runs the [tasks] (arguments for Gradle: names or paths) with the arguments of the view; the focus stays where it is. */
    private fun runTasks(tasks: List<String>) {
        val runner = runner ?: return
        val installation = installation ?: return
        if (tasks.isEmpty() || session?.projectTrust?.allows(GradleTrustCheck.ID) != true) return
        val arguments = runPane.arguments.text
        runner.start(
            GradleJob.Tasks(tasks),
            command = { GradleCommand.run(installation, arguments, tasks) },
            arguments = arguments,
        )
    }

    /** Focuses the source, or the tasks while they are shown alone; a failed run no longer marks the tab. */
    override fun focus() {
        runner?.acknowledge()
        if (split.mode.get() != SplitMode.OTHER) return editor.focus()
        if (tasks.tree.scene != null) {
            tasks.tree.requestFocus()
        } else {
            Platform.runLater { if (!disposed && tasks.tree.scene != null) tasks.tree.requestFocus() }
        }
    }

    /** Shows the source beside the tasks if only the tasks are shown, then goes to [line]. */
    override fun showLine(line: Int) = showPosition(line, 0)

    /** Shows the source beside the tasks if only the tasks are shown, then goes to [column] of [line]. */
    override fun showPosition(
        line: Int,
        column: Int,
    ) {
        if (split.mode.get() == SplitMode.OTHER) split.mode.set(SplitMode.SPLIT)
        editor.showPosition(line, column)
    }

    override fun revealRange(range: TextRange) {
        if (split.mode.get() == SplitMode.OTHER) split.mode.set(SplitMode.SPLIT)
        editor.revealRange(range)
    }

    override fun focusText() {
        if (split.mode.get() == SplitMode.OTHER) tasks.tree.requestFocus() else editor.focusText()
    }

    /**
     * Follows the file to [to] if it has the same name (the same viewer shows it), finds its Gradle again and shows the
     * history stored for the new path.
     */
    override fun moved(to: Path): Boolean {
        val name = to.fileName?.toString() ?: return false
        if (!name.equals(file.fileName.toString(), ignoreCase = true) || !editor.moved(to)) return false
        file = to.toAbsolutePath().normalize()
        buildTasks?.moved()
        history?.reload()
        return true
    }

    override fun dispose() {
        disposed = true
        runner?.dispose()
        buildTasks?.close()
        activityWrapper.unbind()
        editor.dispose()
    }

    private companion object {
        const val CSS = "/dev/sluide/gradle/view/gradle-view.css"
    }
}
