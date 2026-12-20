package dev.sluide.testruns.ui

import dev.sluide.editors.area.EditorTab
import dev.sluide.editors.core.ConstantValue
import dev.sluide.testruns.TestRuns
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import org.kordamp.ikonli.javafx.FontIcon

/**
 * The Tests tab of a window (ADR 0217): one at a time, reused by every run. Closing it while a run goes asks first
 * ([closeWarning], as editor tabs ask); closing stops the run, then forgets the results ([TestRuns.clear]). [onDispose]
 * runs once it is closed.
 */
internal class TestsTab(
    val view: TestsView,
    private val runs: TestRuns,
    private val onDispose: () -> Unit,
) : EditorTab {
    override val title: ObservableValue<String> = ConstantValue("Tests")
    override val tooltip: String = "Test runs: results and output"
    override val content: Node get() = view.node
    override val closeWarning: String? get() = runs.closeWarning()

    override fun icon(): Node = FontIcon("mdi2t-test-tube")

    /** Stops a running run first, so that it ends into the results it forgets (ADR 0217). */
    override fun dispose() {
        view.dispose()
        runs.stop()
        runs.clear()
        onDispose()
    }
}
