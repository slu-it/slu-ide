package dev.sluide.testruns

import kotlin.time.Duration

/**
 * One test of a run: the [suite] key its tool reported it in ([TestEvent.SuiteStarted]) and its [name] as the tool
 * prints it (`a::b::it_works`).
 */
data class TestId(
    val suite: String,
    val name: String,
)

/** How a test ended. */
enum class TestStatus { PASSED, FAILED, IGNORED }

/**
 * What a [TestOutputParser] read from a run's output (ADR 0217). Events of one run come in the order the output showed
 * them; [TestRunState] builds the tree from them.
 */
sealed interface TestEvent {
    /** A suite (a test binary, `unittests src/lib.rs`) started; [suite] is its key, [label] the text the tree shows. */
    data class SuiteStarted(
        val suite: String,
        val label: String,
    ) : TestEvent

    /**
     * A test started; it shows as running until its [TestFinished]. Not needed for tools that report only ended tests.
     * Again for a test that is running: changes nothing; for one that ended: it runs again and its result, detail and
     * duration are dropped. Its earlier output stays, and later [TestOutput] is appended to it.
     * [path] is as in [TestFinished].
     */
    data class TestStarted(
        val id: TestId,
        val path: List<String>? = null,
    ) : TestEvent

    /**
     * A test ended; [detail] is shown next to it, e.g. a benchmark's result or an ignore reason. [path] is its place in
     * the tree: the labels below the suite, its own last; `null` (or empty): its name split at `::`. The place a test
     * was first reported at stays. [duration] is how long it took; `null`: the tool does not say.
     */
    data class TestFinished(
        val id: TestId,
        val status: TestStatus,
        val detail: String? = null,
        val path: List<String>? = null,
        val duration: Duration? = null,
    ) : TestEvent

    /**
     * Output of a test (captured stdout and stderr, a panic message), one or more lines without the last line break;
     * several of them are joined with line breaks. May arrive before or after the test's [TestFinished].
     */
    data class TestOutput(
        val id: TestId,
        val text: String,
    ) : TestEvent

    /** A suite ended; [crashed] when it ended without a result (the process exited or aborted in a test). */
    data class SuiteFinished(
        val suite: String,
        val crashed: Boolean = false,
    ) : TestEvent

    /**
     * The build failed before or between the suites; [message] says what failed, [headline] what the run's status shows
     * ("Collection failed").
     */
    data class BuildFailed(
        val message: String,
        val headline: String = "Build failed",
    ) : TestEvent
}

/**
 * Reads the output of one test run, line by line, in the order it was printed; a new instance per run. Called on the
 * JavaFX thread.
 */
interface TestOutputParser {
    /** [line] of the output, without its line break; the events it completes. */
    fun line(line: String): List<TestEvent>

    /**
     * [line] of the run's report file ([TestRunRequest.reportVariable]), without its line break; the events it
     * completes. Their texts lose the terminal's escape sequences afterwards, a [TestId] stays as it is. All lines
     * come before [ended]; a line of the output and one of the report written at the same time come in either order.
     */
    fun report(line: String): List<TestEvent> = emptyList()

    /**
     * The process ended with [exitCode] and its output and its report were read to the end; the events still open.
     * Their texts lose the terminal's escape sequences as those of [report].
     */
    fun ended(exitCode: Int): List<TestEvent>
}

/**
 * Which side of the editor area a run came from; the Tests tab opens on the other one. `null`: not from an editor. Part
 * of the test-runs API: the editor area has no such type, the window maps its sides to it (ADR 0217).
 */
enum class SourceSide { LEFT, RIGHT }
