package dev.sluide.testruns

import javafx.beans.property.ReadOnlyIntegerProperty
import javafx.beans.property.ReadOnlyIntegerWrapper
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.collections.FXCollections
import javafx.collections.ObservableList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds

/** Where a test run is. */
sealed interface TestRunStatus {
    /** Nothing ran yet, or the results were cleared. */
    data object Idle : TestRunStatus

    data object Running : TestRunStatus

    /** The process ended with exit code 0 and no test failed and no suite crashed. */
    data object Passed : TestRunStatus

    /** A test failed or a suite crashed, or the process ended with [exitCode] other than 0. */
    data class Failed(
        val exitCode: Int,
    ) : TestRunStatus

    /** The build failed ([TestEvent.BuildFailed]); [message] and [headline] are the first failure's. */
    data class BuildFailed(
        val message: String,
        val headline: String = "Build failed",
    ) : TestRunStatus

    /** Thoreau stopped it, whatever the process's exit code was. */
    data object Stopped : TestRunStatus

    /** The process did not start; [message] says why. */
    data class CouldNotStart(
        val message: String,
    ) : TestRunStatus
}

/** How much of a run's output the log keeps at most: the last lines, by count and characters. */
internal const val LOG_MAX_LINES = 50_000
internal const val LOG_MAX_CHARS = 2 * 1024 * 1024

/** The log's first line once it dropped lines. */
internal const val LOG_DROPPED = "… earlier output dropped: the log keeps the end of the output"

/**
 * The read model of one test run (ADR 0217), which the Tests tab shows: [label], [status], the counts, the time, the
 * results tree under [suites], each test's own output and the whole [log]. A new instance for every run; [TestRuns]
 * replaces its `state` with it. Everything changes in place on the JavaFX thread, in steps of a batch of output lines:
 * the [suites] and every node's children are observable lists that only grow, a node's status, detail and output are
 * properties, and the [log] grows at its end and loses lines at its start beyond its bound.
 */
class TestRunState internal constructor(
    val label: String,
    private val clock: () -> Long = System::nanoTime,
    private val maxLogLines: Int = LOG_MAX_LINES,
    private val maxLogChars: Int = LOG_MAX_CHARS,
    /**
     * The request this run ran; `null` for the empty state before the first run and after `clear()`. The Tests tab
     * navigates ([TestRunRequest.navigate]) and resolves links ([TestRunRequest.resolveLink]) through the request of
     * the state it shows, so they always belong to the run on screen.
     */
    val request: TestRunRequest? = null,
) {
    private val startedAt = clock()

    private val statusWrapper = ReadOnlyObjectWrapper<TestRunStatus>(TestRunStatus.Idle)

    val status: ReadOnlyObjectProperty<TestRunStatus> = statusWrapper.readOnlyProperty

    private val passedWrapper = ReadOnlyIntegerWrapper()
    private val failedWrapper = ReadOnlyIntegerWrapper()
    private val ignoredWrapper = ReadOnlyIntegerWrapper()

    /** The number of tests that passed so far; updated once per batch of output lines. */
    val passed: ReadOnlyIntegerProperty = passedWrapper.readOnlyProperty

    /** The number of tests that failed so far; updated once per batch of output lines. */
    val failed: ReadOnlyIntegerProperty = failedWrapper.readOnlyProperty

    /** The number of tests ignored so far; updated once per batch of output lines. */
    val ignored: ReadOnlyIntegerProperty = ignoredWrapper.readOnlyProperty

    private val totalWrapper = ReadOnlyObjectWrapper<Duration?>(null)

    /** How long the run took; `null` until it ended. */
    val total: ReadOnlyObjectProperty<Duration?> = totalWrapper.readOnlyProperty

    private val suiteList = FXCollections.observableArrayList<TestNode>()

    /** The suites, in the order they started; the nodes below the run. */
    val suites: ObservableList<TestNode> = FXCollections.unmodifiableObservableList(suiteList)

    private val logLines = FXCollections.observableArrayList<String>()

    /**
     * The whole output, line by line, without the terminal's escape sequences. Beyond [LOG_MAX_LINES] lines or
     * [LOG_MAX_CHARS] characters the oldest lines are dropped, and the first line then says so.
     */
    val log: ObservableList<String> = FXCollections.unmodifiableObservableList(logLines)

    /** How long the run has taken so far, or took. */
    fun elapsed(): Duration = total.get() ?: (clock() - startedAt).nanoseconds

    private val suitesByKey = HashMap<String, TestNode>()

    /** By id, in the order they were first reported. */
    private val tests = LinkedHashMap<TestId, TestNode>()
    private val outputs = HashMap<TestId, MutableList<String>>()
    private val failedTests = LinkedHashSet<TestId>()
    private val changedOutputs = LinkedHashSet<TestId>()
    private var passedCount = 0
    private var failedCount = 0
    private var ignoredCount = 0
    private var crashed = false
    private var buildFailure: TestEvent.BuildFailed? = null
    private var logChars = 0
    private var logDropped = false

    /** The node of the suite [key], if it was reported. */
    fun suite(key: String): TestNode? = suitesByKey[key]

    /** The node of the test [id], if it started or ended. */
    fun test(id: TestId): TestNode? = tests[id]

    /** The output of the test [id]; empty for none. */
    fun outputOf(id: TestId): String = outputs.getOrDefault(id, emptyList()).joinToString("\n")

    /** The tests that failed or crashed, in the order they were reported. */
    fun failedTests(): List<TestId> = failedTests.toList()

    /** The run started. */
    internal fun started() = statusWrapper.set(TestRunStatus.Running)

    /**
     * A batch of output: [lines] for the log, and the [events] the parser read from them, in order. The tests' output
     * and the counts are published once, at the end.
     */
    internal fun update(
        lines: List<String>,
        events: List<TestEvent>,
    ) {
        appendLog(lines)
        events.forEach(::apply)
        for (id in changedOutputs) tests[id]?.showOutput(outputOf(id))
        changedOutputs.clear()
        publishCounts()
    }

    private fun publishCounts() {
        passedWrapper.set(passedCount)
        failedWrapper.set(failedCount)
        ignoredWrapper.set(ignoredCount)
    }

    /**
     * The process ended with [exitCode]; [stopped] if Thoreau stopped it. Decides the status. A test still running then
     * was stopped with the run, or else crashed, which counts as failed.
     */
    internal fun ended(
        exitCode: Int,
        stopped: Boolean,
    ) {
        for ((id, test) in tests.filterValues { it.fixed == TestNodeStatus.RUNNING }) {
            if (stopped) {
                show(id, test, TestNodeStatus.STOPPED, null)
            } else {
                show(id, test, TestNodeStatus.CRASHED, "crashed")
            }
        }
        publishCounts()
        for (suite in suiteList) {
            if (suite.fixed == TestNodeStatus.RUNNING) suite.fixed = if (stopped) TestNodeStatus.STOPPED else null
        }
        val failure = buildFailure
        statusWrapper.set(
            when {
                stopped -> TestRunStatus.Stopped
                failure != null -> TestRunStatus.BuildFailed(failure.message, failure.headline)
                failedCount > 0 || crashed || exitCode != 0 -> TestRunStatus.Failed(exitCode)
                else -> TestRunStatus.Passed
            },
        )
        totalWrapper.set(elapsed())
    }

    /** The process did not start. */
    internal fun couldNotStart(message: String) {
        statusWrapper.set(TestRunStatus.CouldNotStart(message))
        totalWrapper.set(elapsed())
    }

    private fun apply(event: TestEvent) {
        when (event) {
            is TestEvent.SuiteStarted -> {
                suiteNode(event.suite, event.label)
            }

            is TestEvent.TestStarted -> {
                show(event.id, testNode(event.id, event.path), TestNodeStatus.RUNNING, null)
            }

            is TestEvent.TestFinished -> {
                show(
                    event.id,
                    testNode(event.id, event.path),
                    statusOf(event.status),
                    event.detail,
                    event.duration,
                )
            }

            is TestEvent.TestOutput -> {
                outputs.getOrPut(event.id) { mutableListOf() } += event.text
                changedOutputs += event.id
            }

            is TestEvent.SuiteFinished -> {
                crashed = crashed || event.crashed
                suiteNode(event.suite, event.suite).fixed = if (event.crashed) TestNodeStatus.CRASHED else null
            }

            is TestEvent.BuildFailed -> {
                if (buildFailure == null) buildFailure = event
            }
        }
    }

    private fun suiteNode(
        key: String,
        label: String,
    ): TestNode =
        suitesByKey.getOrPut(key) { TestNode(TestNodeKind.SUITE, label, key, null, null).also { suiteList += it } }

    /** The node of the test [id], added at [path] below its suite if it is new. */
    private fun testNode(
        id: TestId,
        path: List<String>?,
    ): TestNode =
        tests.getOrPut(id) {
            val parts = path?.ifEmpty { null } ?: nameParts(id.name)
            var parent = suiteNode(id.suite, id.suite)
            for (module in parts.dropLast(1)) parent = parent.module(module)
            changedOutputs += id
            parent.addTest(parts.last(), id)
        }

    /** The [test] with [id] now has [status], [detail] and [duration] in place of what it showed; counts it anew. */
    private fun show(
        id: TestId,
        test: TestNode,
        status: TestNodeStatus,
        detail: String?,
        duration: Duration? = null,
    ) {
        val before = test.fixed
        test.fixed = status
        test.showDetail(detail)
        test.showDuration(duration)
        count(before, -1)
        count(status, 1)
        test.parent?.count(before, status)
        if (status in FAILURES) failedTests += id else failedTests -= id
    }

    /** Counts [delta] tests more (or fewer) with [status]; `null`, running and stopped ones are not counted. */
    private fun count(
        status: TestNodeStatus?,
        delta: Int,
    ) {
        when (status) {
            TestNodeStatus.PASSED -> {
                passedCount += delta
            }

            in FAILURES -> {
                failedCount += delta
            }

            TestNodeStatus.IGNORED -> {
                ignoredCount += delta
            }

            else -> {}
        }
    }

    /**
     * Adds [lines] to the log; beyond its bounds drops the oldest lines, also of [lines], and puts [LOG_DROPPED] first.
     */
    private fun appendLog(lines: List<String>) {
        val first = if (logDropped) 1 else 0
        val kept = logLines.size - first
        var count = kept + lines.size
        var chars = logChars + lines.sumOf { it.length }
        var dropped = 0
        while (count > maxLogLines || chars > maxLogChars) {
            chars -= (if (dropped < kept) logLines[first + dropped] else lines[dropped - kept]).length
            count--
            dropped++
        }
        logChars = chars
        if (dropped > 0) {
            logLines.remove(first, first + minOf(dropped, kept))
            if (!logDropped) logLines.add(0, LOG_DROPPED)
            logDropped = true
        }
        logLines.addAll(lines.subList(maxOf(dropped - kept, 0), lines.size))
    }
}

/** What counts as a failed test. */
private val FAILURES = setOf(TestNodeStatus.FAILED, TestNodeStatus.CRASHED)

/** A test's name split into its modules and its own name at `::`; whole if it has a space or an empty part. */
private fun nameParts(name: String): List<String> {
    val parts = name.split("::")
    return if (name.any(Char::isWhitespace) || parts.any(String::isEmpty)) listOf(name) else parts
}

private fun statusOf(status: TestStatus) =
    when (status) {
        TestStatus.PASSED -> TestNodeStatus.PASSED
        TestStatus.FAILED -> TestNodeStatus.FAILED
        TestStatus.IGNORED -> TestNodeStatus.IGNORED
    }
