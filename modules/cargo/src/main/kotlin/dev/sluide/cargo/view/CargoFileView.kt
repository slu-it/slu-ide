package dev.sluide.cargo.view

import dev.sluide.cargo.model.CargoCommands
import dev.sluide.cargo.model.PackageAction
import dev.sluide.commandruns.ArgumentHistory
import dev.sluide.commandruns.CommandRunner
import dev.sluide.commandruns.RunPane
import dev.sluide.commandruns.ShellWords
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
import dev.sluide.rustcommon.INSTALL_RUST_TAB
import dev.sluide.rustcommon.RUSTUP_INSTALL_COMMAND
import dev.sluide.rustcommon.isCargoToml
import javafx.application.Platform
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.beans.value.ObservableValue
import javafx.geometry.Orientation
import javafx.scene.Node
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.SplitPane
import javafx.scene.control.Tooltip
import javafx.scene.layout.BorderPane
import javafx.scene.text.Font
import javafx.stage.Window
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The view of `Cargo.toml`: the file's [editor] beside the workspace's packages and targets above the terminal of their
 * runs, in Split. The packages load once per root and window ([CargoPackages]) through the window's [CargoViews];
 * runs need no trust (ADR 0089).
 */
internal class CargoFileView(
    file: Path,
    private val editor: CodeEditor,
    private val stopGrace: Duration = 5.seconds,
) : EditableFileView by editor,
    TextEditableView {
    /** The file shown; it changes when the file is [moved]. */
    var file: Path = file.toAbsolutePath().normalize()
        private set

    val packages = PackageTreePane()
    val runPane = RunPane("e.g. --release or -- --help", "The output of the commands you run shows here.")

    private val cargoPane =
        // Half each: a divider's default position.
        SplitPane(packages.node, runPane.node).apply { orientation = Orientation.VERTICAL }

    val split = SourceSplit(editor.node, cargoPane, "Cargo", "cargo-mode", SplitMode.SPLIT)

    val refresh = toolbarButton("Refresh", "Load the packages again") { cargoPackages?.refresh() }

    /** Check Crate Versions of this manifest's text, unsaved edits included (ADR 0216); disabled while a check runs. */
    val checkVersions: Button =
        toolbarButton("Check Crate Versions", "Look up newer versions of the dependencies on crates.io") {
            views?.let { it.crateChecks.start(file, editor.text, root.scene?.window) }
        }

    /** The package actions, on the selected package or target's package, else the opened manifest's. */
    val actions: Map<PackageAction, Button> =
        PackageAction.entries.associateWith { action ->
            toolbarButton(action.label, "cargo ${action.name.lowercase()} of the selected package") {
                actionPackage()?.let { run(CargoRun.Action(action, it)) }
            }
        }

    /** Soft Wrap (ADR 0130), Refresh, Check Crate Versions, the package actions and the modes. */
    val toolbar =
        WrappingToolbar().apply {
            styleClass += "cargo-toolbar"
            leading.setAll(
                ToolbarGroup(listOf(editor.softWrapButton)),
                ToolbarGroup(listOf(refresh)),
                ToolbarGroup(listOf(checkVersions)),
                ToolbarGroup(actions.values.toList()),
            )
            trailing.setAll(split.modeGroup)
        }

    private val root =
        BorderPane(split.node).apply {
            styleClass += "cargo-view"
            top = toolbar
            stylesheets += checkNotNull(CargoFileView::class.java.getResource(CSS)).toExternalForm()
        }

    override val node: Node get() = root

    /**
     * Asked before a run stops the running one: whether to stop it. Shows a dialog owned by the view's window; tests
     * replace it.
     */
    var confirmStop: (running: CargoJob, next: CargoJob) -> Boolean = { running, next ->
        stopAlert(stopQuestion(running, next), root.scene?.window).showAndWait().orElse(ButtonType.CANCEL) ==
            ButtonType.OK
    }

    private var views: CargoViews? = null
    var runner: CommandRunner<CargoJob>? = null
        private set
    private var cargoPackages: CargoPackages? = null

    /** The arguments of the manifest's runs (ADR 0091); `null` until the [runner] is. */
    private var history: ArgumentHistory? = null

    private val activityWrapper = ReadOnlyObjectWrapper(ViewActivity.NONE)
    private var disposed = false

    /** The workspace root the runs start in; `null` until it is found, and outside the project folder. */
    val workspaceRoot: Path? get() = cargoPackages?.root

    init {
        // Soft Wrap (ADR 0130) shows with the source side only, Refresh and the actions with the Cargo side.
        editor.softWrapButton.visibleProperty().bind(split.mode.map { it != SplitMode.OTHER })
        editor.softWrapButton.managedProperty().bind(editor.softWrapButton.visibleProperty())
        for (button in listOf(refresh, checkVersions) + actions.values) {
            button.visibleProperty().bind(split.mode.map { it != SplitMode.SOURCE })
            button.managedProperty().bind(button.visibleProperty())
        }
        // The editor font the tab gives its content is for the source; the Cargo side uses the UI font.
        Font.getDefault().let { font ->
            val css = "-fx-font-family: \"${font.family}\"; -fx-font-size: ${font.size}px;"
            cargoPane.style = css
            toolbar.style = css
        }
        // Nothing to check without the window's services.
        checkVersions.isDisable = true
        packages.onRun = ::run
        packages.onLink = ::follow
        // subscribe gives the current value at once: the actions start disabled.
        packages.tree.selectionModel
            .selectedItemProperty()
            .subscribe { _ -> updateActions() }
        runPane.rerun.setOnAction { runner?.last?.let { run(it.run) } }
    }

    override val text: String get() = editor.text

    override val canReplaceText: Boolean get() = editor.canReplaceText

    override fun replaceText(text: String): Boolean = editor.replaceText(text)

    override val activity: ObservableValue<ViewActivity> get() = activityWrapper.readOnlyProperty

    override val closeWarning: String? get() = runner?.closeWarning(file.fileName.toString())

    /** Gives the editor the host too; the first host with the window's [CargoViews] loads the packages. */
    override var host: FileViewHost?
        get() = editor.host
        set(value) {
            editor.host = value
            val views = value?.windowService(CargoViews::class.java)
            if (views != null && this.views == null && !disposed) attach(views)
        }

    private fun attach(views: CargoViews) {
        this.views = views
        checkVersions.disableProperty().bind(views.crateChecks.running)
        val history = ArgumentHistory(views.runSession.histories, { file }, { host?.projectFolder })
        this.history = history
        val runner =
            CommandRunner<CargoJob>(
                views.runSession,
                runPane,
                { workspaceRoot ?: file.parent },
                { running, next -> confirmStop(running, next) },
                history = history,
                grace = stopGrace,
            )
        this.runner = runner
        activityWrapper.bind(runner.activity)
        val cargoPackages = CargoPackages(views, packages, { file }, { host?.projectFolder })
        cargoPackages.onShown = ::updateActions
        this.cargoPackages = cargoPackages
        // Not while the host is being set: the project folder may follow. A closed controller ignores it.
        Platform.runLater(cargoPackages::opened)
    }

    private fun actionPackage() = cargoPackages?.let { actionPackage(packages.selectedRow, it.workspace, it.manifest) }

    private fun updateActions() {
        val none = actionPackage() == null
        actions.values.forEach { it.isDisable = none }
    }

    /**
     * Runs [run] with the words of the Arguments field last, in the workspace root, through the window's terminals; the
     * focus stays where it is. An unclosed quote shows in the status line and runs nothing.
     */
    private fun run(run: CargoRun) {
        val runner = runner ?: return
        val views = views ?: return
        val arguments = runPane.arguments.text
        runner.start(
            CargoJob(run),
            command = { CargoCommands.commandLine(views.cargoPath, run.arguments(ShellWords.tokenize(arguments))) },
            arguments = arguments,
        )
    }

    private fun follow(link: NoteLink) {
        val views = views ?: return
        when (link) {
            NoteLink.REVIEW -> {
                views.reviewTrust()
            }

            NoteLink.INSTALL -> {
                views.runInTerminal(
                    workspaceRoot ?: file.parent,
                    INSTALL_RUST_TAB,
                    RUSTUP_INSTALL_COMMAND,
                )
            }

            NoteLink.RETRY -> {
                cargoPackages?.retry()
            }
        }
    }

    /** Focuses the source, or the tree while the Cargo side is shown alone; a failed run no longer marks the tab. */
    override fun focus() {
        runner?.acknowledge()
        if (split.mode.get() != SplitMode.OTHER) return editor.focus()
        if (packages.tree.scene != null) {
            packages.tree.requestFocus()
        } else {
            Platform.runLater { if (!disposed && packages.tree.scene != null) packages.tree.requestFocus() }
        }
    }

    /** Shows the source beside the packages if only they are shown, then goes to [line]. */
    override fun showLine(line: Int) = showPosition(line, 0)

    /** Shows the source beside the packages if only they are shown, then goes to [column] of [line]. */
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
        if (split.mode.get() == SplitMode.OTHER) packages.tree.requestFocus() else editor.focusText()
    }

    /**
     * Follows the file to [to] if it is a `Cargo.toml` too (the same viewer shows it), finds its workspace again and
     * shows the history stored for the new path.
     */
    override fun moved(to: Path): Boolean {
        if (!isCargoToml(to) || !editor.moved(to)) return false
        file = to.toAbsolutePath().normalize()
        cargoPackages?.opened()
        history?.reload()
        return true
    }

    override fun dispose() {
        disposed = true
        checkVersions.disableProperty().unbind()
        runner?.dispose()
        cargoPackages?.close()
        editor.dispose()
    }

    private fun toolbarButton(
        label: String,
        tip: String,
        action: () -> Unit,
    ) = Button(label).apply {
        isFocusTraversable = false
        tooltip = Tooltip(tip)
        setOnAction { action() }
    }

    private companion object {
        const val CSS = "/dev/sluide/cargo/view/cargo-view.css"
    }
}

/**
 * The question before a run stops the running one, owned by [owner]: OK stops it. Stopping kills a process, so Cancel
 * is the default button and has the focus: Enter keeps the run (`docs/safety.md`, as git-log's `cancelFirst`).
 */
internal fun stopAlert(
    question: String,
    owner: Window?,
): Alert =
    Alert(Alert.AlertType.CONFIRMATION, question, ButtonType.OK, ButtonType.CANCEL).apply {
        initOwner(owner)
        title = "Cargo"
        headerText = null
        (dialogPane.lookupButton(ButtonType.OK) as Button).isDefaultButton = false
        // The dialog focuses its default button once shown.
        (dialogPane.lookupButton(ButtonType.CANCEL) as Button).isDefaultButton = true
    }
