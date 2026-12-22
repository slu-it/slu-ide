package dev.sluide.pythontests.run

import dev.sluide.testruns.TestEvent
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestOutputParser
import dev.sluide.testruns.TestStatus
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString

/**
 * Reads the report of `runner.py` (ADR 0218), one JSON object per line: a suite per test file, its tests, what went
 * wrong before them. A test's suite is its file relative to [folder] (the working folder's real path), its name its
 * classes and function joined by `::`, with `[case]` behind a parametrized one; what a rerun and the way to the source
 * need of each test goes into [tests]. [python] names the interpreter in messages (`python3`, `.venv`). The log is the
 * output's, which the engine keeps. One instance per run, FX thread. No line makes it throw.
 */
internal class PytestReportParser(
    private val folder: Path,
    private val python: String,
    private val tests: ReportedTests,
) : TestOutputParser {
    /** What one start of pytest reported; a rerun that runner.py starts over gets a new one. */
    private class Run {
        /** The tests of each suite as collected. */
        val expected = mutableMapOf<String, Int>()

        /** The suites that started, in their order. */
        val suites = LinkedHashMap<String, Suite>()

        /** The tests that started and have not ended, with their node ids. */
        val open = LinkedHashMap<TestId, String>()

        /** The suites of the files of which something could not be collected: crashed, however their tests end. */
        val broken = LinkedHashSet<String>()

        /** The broken files were reported. */
        var brokenReported = false

        /** A test called `pytest.exit()`. */
        var exited = false

        /** pytest started, and `pytest.main` returned: without the latter the report is not whole. */
        var began = false
        var returned = false

        /** pytest said how many tests of which file it runs, naming every file. */
        var countsKnown = false

        /** The status has its headline already. */
        var explained = false
    }

    private class Suite {
        val finished = mutableSetOf<TestId>()
        var ended = false
    }

    private var run = Run()

    override fun line(line: String): List<TestEvent> = emptyList()

    override fun report(line: String): List<TestEvent> {
        val event =
            try {
                JsonMapper.shared().readTree(line)
            } catch (_: JacksonException) {
                return emptyList()
            }
        return when (event.text("event")) {
            "run" -> startOver()
            "session" -> session(event)
            "pytestMissing" -> listOf(pytestMissing())
            "collectionFailed" -> collectionFailed(event)
            "collected" -> collected(event)
            "started" -> started(event)
            "finished" -> finished(event)
            "interrupted" -> interrupted(event)
            "ended" -> returned()
            else -> emptyList()
        }
    }

    override fun ended(exitCode: Int): List<TestEvent> =
        buildList {
            addAll(broken())
            // Suites still running are the engine's to end: it knows whether the run was stopped.
            if (run.exited) addAll(ignoreOpen())
            if (!run.explained) failure(exitCode)?.let(::add)
        }

    /**
     * Whether no result is missing: `pytest.main` returned, or every collected test ended all the same (a project may
     * end the process with `os._exit` in `pytest_sessionfinish`).
     */
    private fun whole(): Boolean =
        run.returned ||
            (
                run.countsKnown &&
                    run.expected.all { (suite, tests) ->
                        run.suites[suite]
                            ?.finished
                            .orEmpty()
                            .size >= tests
                    }
            )

    /** What the run's status has to say beyond its tests; `null` for nothing. */
    private fun failure(exitCode: Int): TestEvent.BuildFailed? {
        val noTest = run.suites.isEmpty()
        return when {
            // A process that exits well, or says nothing of a test, without a whole report: results are missing.
            !whole() && (exitCode == 0 || (run.began && noTest)) -> {
                TestEvent.BuildFailed(
                    "The report of this run is incomplete: the results shown may not be all.",
                    "Results incomplete",
                )
            }

            // 0 is success and 5 pytest's "no tests"; with a test started, the results say what happened.
            noTest && exitCode != 0 && exitCode != 5 -> {
                TestEvent.BuildFailed("pytest could not run: its messages are in the output.", "pytest could not run")
            }

            else -> {
                null
            }
        }
    }

    private fun returned(): List<TestEvent> {
        run.returned = true
        return emptyList()
    }

    /** runner.py starts pytest again for a rerun that found nothing: what the first try said does not count. */
    private fun startOver(): List<TestEvent> {
        run = Run()
        run.began = true
        return emptyList()
    }

    private fun session(event: JsonNode): List<TestEvent> {
        val rootdir = event.absolutePath("rootdir") ?: return emptyList()
        // The request's own run alone: a rerun reports what it was given.
        if (tests.settings != null) return emptyList()
        tests.settings = RunSettings(event.absolutePath("inifile"), rootdir, event.absolutePath("confcutdir"))
        return emptyList()
    }

    private fun interrupted(event: JsonNode): List<TestEvent> {
        // A test's pytest.exit(); after other interrupts the engine knows what the open tests are.
        if (event.text("type") == "Exit") run.exited = true
        return emptyList()
    }

    private fun ignoreOpen(): List<TestEvent> =
        run.open.keys.map { TestEvent.TestFinished(it, TestStatus.IGNORED, "pytest.exit()") }

    private fun pytestMissing(): TestEvent {
        run.explained = true
        return TestEvent.BuildFailed("pytest is not installed for $python.", "pytest is not installed for $python")
    }

    private fun collectionFailed(event: JsonNode): List<TestEvent> {
        val file = event.absolutePath("file") ?: return emptyList()
        run.broken += suiteOf(file)
        return emptyList()
    }

    private fun collected(event: JsonNode): List<TestEvent> {
        val files = event.items("files")
        run.countsKnown = files.isNotEmpty() && files.all { it.absolutePath("file") != null && it.int("tests") != null }
        for (entry in files) {
            val file = entry.absolutePath("file") ?: continue
            val count = entry.int("tests") ?: continue
            run.expected.merge(suiteOf(file), count, Int::plus)
        }
        // With nothing collected runner.py may start over (a rerun), so the broken files wait for the end.
        return if (files.isEmpty()) emptyList() else broken()
    }

    /** The broken files as crashed suites, and the one failed build that names them: the engine keeps only one. */
    private fun broken(): List<TestEvent> {
        if (run.broken.isEmpty() || run.brokenReported) return emptyList()
        val names = run.broken.toList()
        run.brokenReported = true
        run.explained = true
        return names.map { TestEvent.SuiteFinished(it, crashed = true) } +
            TestEvent.BuildFailed("Could not collect ${names.joinToString()}.", "Collection failed")
    }

    private fun started(event: JsonNode): List<TestEvent> {
        val node = event.text("id") ?: return emptyList()
        val file = event.absolutePath("file") ?: return emptyList()
        val names = event.names() ?: return emptyList()
        val parameter = event.text("param")
        val suite = suiteOf(file)
        val id = TestId(suite, names.joinToString("::") + parameter?.let { "[$it]" }.orEmpty())
        if (id in run.open) return emptyList()
        tests[id] =
            ReportedTest(
                file,
                names,
                parameter,
                event.absolutePath("definedIn") ?: file,
                event.int("line")?.takeIf { it >= 0 },
            )
        run.open[id] = node
        val events = mutableListOf<TestEvent>()
        if (suite !in run.suites) {
            run.suites[suite] = Suite()
            events += TestEvent.SuiteStarted(suite, suite)
        }
        events += TestEvent.TestStarted(id, names + listOfNotNull(parameter?.let { "[$it]" }))
        return events
    }

    private fun finished(event: JsonNode): List<TestEvent> {
        val node = event.text("id") ?: return emptyList()
        val id =
            run.open
                .filterValues { it == node }
                .keys
                .firstOrNull() ?: return emptyList()
        val reason = event.text("reason")?.ifEmpty { null }
        val (status, detail) =
            when (event.text("outcome")) {
                "passed" -> TestStatus.PASSED to null
                "failed" -> TestStatus.FAILED to phases(event)
                "skipped" -> TestStatus.IGNORED to reason
                "xfailed" -> TestStatus.IGNORED to listOfNotNull("xfail", reason).joinToString(": ")
                "xpassed" -> TestStatus.PASSED to "xpass"
                "crashed" -> TestStatus.FAILED to "worker crashed"
                else -> return emptyList()
            }
        run.open -= id
        val events = mutableListOf<TestEvent>()
        testOutput(event).ifEmpty { null }?.let { events += TestEvent.TestOutput(id, it) }
        events += TestEvent.TestFinished(id, status, detail, duration = event.seconds("duration"))
        val suite = run.suites.getValue(id.suite)
        suite.finished += id
        if (!suite.ended && suite.finished.size == run.expected[id.suite]) {
            suite.ended = true
            events += TestEvent.SuiteFinished(id.suite, crashed = id.suite in run.broken)
        }
        return events
    }

    private fun phases(event: JsonNode): String? {
        val failed = event.items("failures").mapNotNull { it.text("phase") }
        val named = listOf("setup", "teardown").filter { it in failed }
        return named.takeIf { it.isNotEmpty() }?.joinToString(" and ", prefix = "error in ")
    }

    private fun suiteOf(file: Path): String =
        if (file.startsWith(folder)) folder.relativize(file).invariantSeparatorsPathString else file.toString()
}
