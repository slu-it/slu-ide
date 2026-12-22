package dev.sluide.testruns.ui

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.testruns.ScriptedParser
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestNode
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testruns.TestRunState
import dev.sluide.testruns.TestRuns
import dev.sluide.testruns.process.FakeTestProcess
import javafx.application.Platform
import javafx.scene.Scene
import javafx.scene.control.TreeCell
import javafx.scene.control.TreeItem
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.testfx.api.FxRobot
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds

/**
 * The Tests tab of a [TestRuns] whose commands are [FakeTestProcess]es and whose output a [ScriptedParser] reads; the
 * tab's content is the scene. What the window would do (open the tab, a file) is recorded in [calls].
 */
abstract class TestsViewUiFixture {
    internal lateinit var stage: Stage
    internal val processes = CopyOnWriteArrayList<FakeTestProcess>()
    internal val calls = CopyOnWriteArrayList<String>()

    /** What `resolveLink` of the requests finds unless they are given their own: a printed path to its file. */
    internal val files = mutableMapOf<String, Path>()

    /** Whether the next processes end on their own when stopped; tests end the others by hand. */
    internal var endWhenStopped = true

    /** The paths the requests' `resolveLink` was asked for, in order. */
    internal val resolved = CopyOnWriteArrayList<String>()

    internal lateinit var runs: TestRuns
    internal lateinit var tab: TestsTab
    internal val view: TestsView get() = tab.view

    internal fun startView(stage: Stage) {
        this.stage = stage
        createRuns()
        tab = runs.createTab() as TestsTab
        stage.scene = Scene(StackPane(tab.content), 900.0, 500.0)
        stage.show()
    }

    /** A [TestRuns] as the window has it, with fakes in place of the processes and of what the window does. */
    internal fun createRuns() {
        runs =
            TestRuns(BackgroundTasks.forTests {}, emptyMap()).apply {
                startProcess = { _, _, _ ->
                    (if (endWhenStopped) FakeTestProcess() else FakeTestProcess(onStop = {})).also { processes += it }
                }
                startThread = { name, task -> Thread.ofVirtual().name(name).start(task) }
                openTab = { side -> calls += "open tab $side" }
                openFile = { file, line -> calls += "open $file:$line" }
                confirmStop = { true }
            }
    }

    @AfterEach
    fun endRuns() {
        // A run still going would keep its reader thread waiting for output.
        processes.forEach {
            it.close()
            it.exit(0)
        }
    }

    internal fun request(
        label: String = "cargo test",
        rerunFailed: ((List<TestId>) -> TestRunRequest)? = null,
        links: Map<String, Path> = files,
        navigates: Boolean = true,
    ): TestRunRequest =
        TestRunRequest(
            label = label,
            folder = Path.of("/work/demo"),
            commandLine = label,
            environment = emptyMap(),
            unsavedRoot = Path.of("/work/demo"),
            parser = { ScriptedParser() },
            rerunFailed = rerunFailed,
            navigate = if (navigates) { id -> calls += "navigate ${id.suite} ${id.name}" } else null,
            resolveLink = { path ->
                resolved += path
                links[path]
            },
        )

    internal fun run(
        robot: FxRobot,
        request: TestRunRequest = request(),
    ) = robot.interact { runs.run(request, null) }

    /** The last run prints [lines]; returns once its log ends with them. */
    internal fun print(vararg lines: String) {
        processes.last().print(lines.joinToString("") { "$it\n" })
        waitUntil {
            runs.state
                .get()
                .log
                .takeLast(lines.size) == lines.toList()
        }
    }

    /** The last run ends with [exitCode]; returns once it ended. */
    internal fun finish(exitCode: Int = 0) {
        processes.last().apply {
            close()
            exit(exitCode)
        }
        waitUntil { !runs.running.get() }
    }

    /** Waits until [condition], read on the FX thread, holds. */
    internal fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (!onFx(condition)) {
            if (System.nanoTime() > deadline) fail("timed out")
            Thread.sleep(20)
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    internal fun <T> onFx(read: () -> T): T =
        if (Platform.isFxApplicationThread()) read() else WaitForAsyncUtils.asyncFx<T> { read() }.get()

    /** The label of a tree item's value: the run's or the node's. */
    internal fun labelOf(item: TreeItem<Any>): String =
        when (val value = item.value) {
            is TestRunState -> value.label
            is TestNode -> value.label
            else -> "$value"
        }

    /**
     * The tree as it is built: each item's label, indented under its parent, `+` before an expanded one with children.
     */
    internal fun rows(): List<String> = onFx { rowsOf(view.results.tree.root, "") }

    private fun rowsOf(
        item: TreeItem<Any>?,
        indent: String,
    ): List<String> {
        if (item == null) return emptyList()
        val mark = if (item.isExpanded && item.children.isNotEmpty()) "+" else ""
        return listOf("$indent$mark${labelOf(item)}") + item.children.flatMap { rowsOf(it, "$indent  ") }
    }

    /** The laid-out cell that shows [labels]' item. */
    internal fun cellOf(vararg labels: String): TreeCell<*> =
        onFx {
            val item = itemAt(*labels)
            stage.scene.root.applyCss()
            stage.scene.root.layout()
            view.results.tree
                .lookupAll(".tree-cell")
                .filterIsInstance<TreeCell<*>>()
                .first { it.treeItem === item }
        }

    /** The item of the tree whose label path from the run row is [labels]. */
    internal fun itemAt(vararg labels: String): TreeItem<Any> =
        onFx {
            labels.fold(view.results.tree.root ?: fail("no tree")) { item, label ->
                item.children.firstOrNull { labelOf(it) == label } ?: fail("no $label under ${labelOf(item)}")
            }
        }
}
