package dev.sluide.testruns

import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.beans.property.ReadOnlyStringProperty
import javafx.beans.property.ReadOnlyStringWrapper
import javafx.collections.FXCollections
import javafx.collections.ObservableList
import java.util.EnumMap
import kotlin.time.Duration

/** What a node of the results tree stands for. */
enum class TestNodeKind { SUITE, MODULE, TEST }

/** What a node of the results tree shows: a test's result, or what its suite or module adds up to. */
enum class TestNodeStatus {
    /** A test that started and did not end yet, a module with such a test, or a suite still running. */
    RUNNING,
    PASSED,
    FAILED,
    IGNORED,

    /** A suite that ended without a result, or a test that was running when the process ended. */
    CRASHED,

    /** A suite or a test that was running when the run was stopped, or a module with such a test. */
    STOPPED,
}

/**
 * A node of a run's results tree (ADR 0217): a suite, a module (a part of test names split at `::`) or a test. Its
 * [children] list and its properties change in place while the run goes, so a view adds and updates tree items
 * incrementally. JavaFX thread.
 */
class TestNode internal constructor(
    val kind: TestNodeKind,
    /** What the tree shows: the suite's label, the module's or the test's last name part. */
    val label: String,
    /** The suite key of the suite this node belongs to (its own for a suite). */
    val suite: String,
    /** The test's id; `null` for suites and modules. */
    val id: TestId?,
    /** The node above; `null` for a suite. */
    internal val parent: TestNode?,
) {
    private val childList = FXCollections.observableArrayList<TestNode>()

    /** Modules, then tests, each in the order they were first reported. */
    val children: ObservableList<TestNode> = FXCollections.unmodifiableObservableList(childList)

    private val statusWrapper = ReadOnlyObjectWrapper(TestNodeStatus.RUNNING)

    /** A test's result, or what a suite's or a module's tests add up to. */
    val status: ReadOnlyObjectProperty<TestNodeStatus> = statusWrapper.readOnlyProperty

    private val detailWrapper = ReadOnlyObjectWrapper<String?>(null)

    /** A test's detail (a benchmark's result, an ignore reason); `null` for none. */
    val detail: ReadOnlyObjectProperty<String?> = detailWrapper.readOnlyProperty

    private val durationWrapper = ReadOnlyObjectWrapper<Duration?>(null)

    /** How long a test took; `null` while it runs, when its tool does not say, and for suites and modules. */
    val duration: ReadOnlyObjectProperty<Duration?> = durationWrapper.readOnlyProperty

    private val outputWrapper = ReadOnlyStringWrapper("")

    /** A test's own output; empty for none and for suites and modules (their output is the run's log). */
    val output: ReadOnlyStringProperty = outputWrapper.readOnlyProperty

    /** The modules among the [children] by label: they lead the list. */
    private val modules = HashMap<String, TestNode>()

    /** How many tests below have each status. */
    private val below = EnumMap<TestNodeStatus, Int>(TestNodeStatus::class.java)

    /** The status that holds whatever the tests below say: a test's own, a running or crashed suite; else `null`. */
    internal var fixed: TestNodeStatus? = if (kind == TestNodeKind.SUITE) TestNodeStatus.RUNNING else null
        set(value) {
            field = value
            refresh()
        }

    /** The module below labelled [label], added if it is new. */
    internal fun module(label: String): TestNode =
        modules.getOrPut(label) {
            TestNode(TestNodeKind.MODULE, label, suite, null, this).also { childList.add(modules.size, it) }
        }

    /**
     * Adds the test [id] below, labelled [label]; a module (`mod tests` and `fn tests`) or another test may have the
     * same label.
     */
    internal fun addTest(
        label: String,
        id: TestId,
    ): TestNode = TestNode(TestNodeKind.TEST, label, suite, id, this).also { childList += it }

    /** A test below changed its status from [before] (`null`: it is new) to [now]; tells the nodes above too. */
    internal fun count(
        before: TestNodeStatus?,
        now: TestNodeStatus,
    ) {
        if (before != null) below.merge(before, -1, Int::plus)
        below.merge(now, 1, Int::plus)
        refresh()
        parent?.count(before, now)
    }

    internal fun showDetail(text: String?) = detailWrapper.set(text)

    internal fun showDuration(duration: Duration?) = durationWrapper.set(duration)

    internal fun showOutput(text: String) = outputWrapper.set(text)

    private fun refresh() =
        statusWrapper.set(
            fixed ?: when {
                isBelow(TestNodeStatus.FAILED) || isBelow(TestNodeStatus.CRASHED) -> TestNodeStatus.FAILED
                isBelow(TestNodeStatus.RUNNING) -> TestNodeStatus.RUNNING
                isBelow(TestNodeStatus.STOPPED) -> TestNodeStatus.STOPPED
                isBelow(TestNodeStatus.PASSED) -> TestNodeStatus.PASSED
                isBelow(TestNodeStatus.IGNORED) -> TestNodeStatus.IGNORED
                else -> TestNodeStatus.PASSED
            },
        )

    private fun isBelow(status: TestNodeStatus) = below.getOrDefault(status, 0) > 0
}
