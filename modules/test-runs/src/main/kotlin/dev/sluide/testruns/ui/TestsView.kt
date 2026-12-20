package dev.sluide.testruns.ui

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.core.cutAtWidth
import dev.sluide.testruns.TestNode
import dev.sluide.testruns.TestNodeKind
import dev.sluide.testruns.TestRunNotice
import dev.sluide.testruns.TestRunState
import dev.sluide.testruns.TestRuns
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.ButtonBase
import javafx.scene.control.Label
import javafx.scene.control.SplitPane
import javafx.scene.control.ToggleButton
import javafx.scene.control.Tooltip
import javafx.scene.layout.BorderPane
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.util.Subscription
import org.kordamp.ikonli.javafx.FontIcon
import java.nio.file.Path

/**
 * The Tests tab's content (ADR 0217): a toolbar (Rerun, Rerun Failed, Stop; Hide Passed; the status text), a notice
 * bar while [TestRuns] shows one, and the results tree beside the output of what is selected in it. It shows the state
 * [TestRuns] holds, and a new tree for each new state. Takes no focus on its own. FX thread.
 */
internal class TestsView(
    private val runs: TestRuns,
) {
    val rerun = iconButton("mdi2r-restart", "Rerun", "tests-rerun") { runs.rerun() }
    val rerunFailed = iconButton("mdi2r-restart-alert", "Rerun Failed", "tests-rerun-failed") { runs.rerunFailed() }
    val stop = iconButton("mdi2s-stop", "Stop", "tests-stop") { runs.stop() }

    val hidePassed =
        ToggleButton(null, FontIcon("mdi2e-eye-off-outline")).apply {
            id = "tests-hide-passed"
            isFocusTraversable = false
            tooltip = Tooltip("Hide Passed")
        }

    val status =
        Label().apply {
            cutAtWidth(STATUS_WIDEST[0], *STATUS_WIDEST.drop(1).toTypedArray())
        }

    val toolbar =
        WrappingToolbar().apply {
            styleClass += "tests-toolbar"
            leading.setAll(ToolbarGroup(listOf(rerun, rerunFailed, stop)), ToolbarGroup(listOf(hidePassed)))
            trailing.setAll(ToolbarGroup(listOf(status)))
        }

    private val noticeText = Label().apply { isWrapText = true }

    /** The links of the shown notice, in its order. */
    val noticeActions = HBox().apply { styleClass += "tests-notice-actions" }

    val notice =
        VBox(noticeText, noticeActions).apply {
            // Hidden until a notice shows: the view's subscription to the notice sets it.
            styleClass += "tests-notice"
        }

    val results =
        ResultsTree { id ->
            runs.state
                .get()
                .request
                ?.navigate
                ?.invoke(id)
        }

    /** The files the shown run's paths resolve to, asked once per path and run. */
    private val links = HashMap<String, Path?>()

    val output =
        OutputPane(
            { path ->
                if (path in links) {
                    links[path]
                } else {
                    runs.state
                        .get()
                        .request
                        ?.resolveLink
                        ?.invoke(path)
                        .also { links[path] = it }
                }
            },
            // The window may set its callback after the tab was created.
        ) { file, line -> runs.openFile(file, line) }

    /** In place of the tree and the output before the first run, unless a notice shows. */
    val empty = Label("No test run yet.").apply { styleClass += "tests-empty" }

    private val split =
        SplitPane(results.tree, output.node).apply {
            styleClass += "tests-split"
            setDividerPositions(0.4)
        }

    private val center = StackPane(split, empty)

    val node: Node =
        BorderPane(center).apply {
            top = VBox(toolbar, notice)
            stylesheets += checkNotNull(TestsView::class.java.getResource(CSS)).toExternalForm()
        }

    /** What the view follows in [runs]. */
    private val subscriptions = mutableListOf<Subscription>()

    /** What it follows in the shown run's state. */
    private var stateWatch = Subscription.EMPTY

    init {
        rerun.disableProperty().bind(runs.rerunEnabled.not())
        rerunFailed.disableProperty().bind(runs.rerunFailedEnabled.not())
        stop.disableProperty().bind(runs.running.not())
        hidePassed.selectedProperty().subscribe { hide -> results.hidePassed = hide }
        results.tree.selectionModel
            .selectedItemProperty()
            .subscribe { item -> showOutputOf(item?.value) }
        subscriptions += runs.state.subscribe(::show)
        subscriptions += runs.notice.subscribe(::showNotice)
    }

    /** Stops following [runs]; the view is not shown again. */
    fun dispose() {
        subscriptions.forEach(Subscription::unsubscribe)
        stateWatch.unsubscribe()
        listOf(rerun, rerunFailed, stop).forEach { it.disableProperty().unbind() }
        results.dispose()
        output.dispose()
    }

    /** Shows a run's [state]: a new tree with its run row selected, its log, its status text. */
    private fun show(state: TestRunState) {
        links.clear()
        val idle = state.request == null
        empty.isVisible = idle
        split.isVisible = !idle
        results.show(state)
        stateWatch.unsubscribe()
        stateWatch =
            listOf(state.status, state.passed, state.failed, state.ignored, state.total)
                .map { value -> value.subscribe { _ -> showStatus(state) } }
                .reduce(Subscription::and)
    }

    private fun showStatus(state: TestRunState) {
        status.text =
            statusText(
                state.status.get(),
                state.passed.get(),
                state.failed.get(),
                state.ignored.get(),
                state.total.get(),
            )
    }

    /** A test's own output; for any other row, or none, the shown run's log. */
    private fun showOutputOf(value: Any?) {
        val test = (value as? TestNode)?.takeIf { it.kind == TestNodeKind.TEST }
        if (test != null) output.showText(test.output) else output.showLog(runs.state.get().log)
    }

    private fun showNotice(shown: TestRunNotice?) {
        empty.isVisible = shown == null && runs.state.get().request == null
        notice.isVisible = shown != null
        notice.isManaged = shown != null
        noticeText.text = shown?.text
        noticeActions.children.setAll(
            shown?.actions.orEmpty().map { action -> Button(action.label).apply { setOnAction { action.perform() } } },
        )
    }

    private fun iconButton(
        icon: String,
        tip: String,
        buttonId: String,
        action: () -> Unit,
    ): ButtonBase =
        Button(null, FontIcon(icon)).apply {
            id = buttonId
            isFocusTraversable = false
            tooltip = Tooltip(tip)
            setOnAction { action() }
        }

    private companion object {
        const val CSS = "/dev/sluide/testruns/ui/tests-view.css"
    }
}
