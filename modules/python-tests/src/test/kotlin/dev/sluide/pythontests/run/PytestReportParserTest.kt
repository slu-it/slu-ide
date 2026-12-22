package dev.sluide.pythontests.run

import dev.sluide.testruns.TestEvent.BuildFailed
import dev.sluide.testruns.TestEvent.SuiteFinished
import dev.sluide.testruns.TestEvent.SuiteStarted
import dev.sluide.testruns.TestEvent.TestFinished
import dev.sluide.testruns.TestEvent.TestOutput
import dev.sluide.testruns.TestEvent.TestStarted
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestRunStatus
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private fun failedBuild(
    headline: String,
    message: String,
) = TestRunStatus.BuildFailed(message, headline)

private val NOT_RUN =
    failedBuild("pytest could not run", "pytest could not run: its messages are in the output.")

private val INCOMPLETE =
    failedBuild("Results incomplete", "The report of this run is incomplete: the results shown may not be all.")

internal class PytestReportParserTest {
    private val id = TestId("t.py", "test_a")

    // --- the recordings in the engine

    @ParameterizedTest
    @CsvSource(
        "basic,          1, 5, 5, 0",
        "basic-py38,     1, 5, 5, 0",
        "basic-7.0,      1, 5, 5, 0",
        "unit,           1, 8, 9, 3",
        "unit-8.4,       1, 6, 11, 3",
        "params,         1, 37, 1, 0",
        "xdist,          1, 9, 3, 0",
        "stop-first,     1, 1, 1, 0",
        "rerunfailures,  1, 1, 1, 0",
        "link-relative,  1, 0, 1, 0",
        "outside-rootdir, 1, 0, 2, 0",
        "outside-rootdir-xdist, 1, 0, 2, 0",
    )
    fun `a recorded run is counted as pytest counted it`(
        name: String,
        exit: Int,
        passed: Int,
        failed: Int,
        ignored: Int,
    ) {
        val replay = Replay(recording(name), exit)

        assertEquals(Triple(passed, failed, ignored), replay.counts, replay.tree().joinToString("\n"))
    }

    @ParameterizedTest
    @CsvSource(
        "crash-exit,          3, false, FAILED",
        "crash-segfault,    139, false, FAILED",
        "slow-SIGINT,         2, false, FAILED",
        "slow-SIGTERM,      143, false, FAILED",
        "slow-SIGKILL,      137, false, FAILED",
        "killed,            137, false, FAILED",
        "rerunfailures,       1, false, FAILED",
        "slow-SIGTERM,      143, true,  STOPPED",
    )
    fun `a test that was running when the process ended is crashed, or stopped with the run`(
        name: String,
        exit: Int,
        stopped: Boolean,
        expected: String,
    ) {
        val replay = Replay(recording(name), exit, stopped)

        val running = replay.tree().filter { "CRASHED" in it || "STOPPED" in it }
        assertTrue(running.any { it.startsWith("  ") }, replay.tree().joinToString("\n"))
        val status = if (expected == "STOPPED") TestRunStatus.Stopped else TestRunStatus.Failed(exit)
        assertEquals(status, replay.status)
    }

    @Test
    fun `a test that closed pytest's descriptors leaves the finished tests`() {
        val replay = Replay(recording("hostile-closerange"), 1)

        assertTrue(replay.state.passed.get() + replay.state.failed.get() > 0, replay.tree().joinToString("\n"))
        assertTrue(replay.events.filterIsInstance<SuiteStarted>().all { s -> SuiteFinished(s.suite) in replay.events })
    }

    @ParameterizedTest
    @MethodSource("headlines")
    fun `a run without a test says why in its status`(
        name: String,
        exit: Int,
        expected: TestRunStatus,
    ) {
        assertEquals(expected, Replay(recording(name), exit).status)
    }

    @Test
    fun `a stopped run stays stopped, whatever the parser says of it`() {
        assertEquals(TestRunStatus.Stopped, Replay(emptyList(), 143, stopped = true).status)
    }

    @Test
    fun `without tests and with a good exit the run passed`() {
        assertEquals(TestRunStatus.Passed, Replay(recording("none"), 0).status)
        // runner.py maps pytest's 5 to 0; a 5 that arrives all the same is "no tests", not a run that could not happen.
        assertTrue(Replay(emptyList(), 5).events.isEmpty())
        assertEquals(emptyList(), Replay(recording("none"), 0).tree())
    }

    @Test
    fun `an internal error with no test says pytest could not run`() {
        assertEquals(NOT_RUN, Replay(recording("internal-error"), 3).status)
    }

    // --- a report that is not whole

    @ParameterizedTest
    @CsvSource(
        // run event, test, ended event, exit code, stopped, the status
        "false, none,     false, 0,   false, INCOMPLETE",
        "true,  none,     false, 0,   false, INCOMPLETE",
        "true,  finished, false, 0,   false, INCOMPLETE",
        "true,  open,     false, 0,   false, INCOMPLETE",
        "false, none,     false, 1,   false, NOT_RUN",
        "true,  none,     false, 1,   false, INCOMPLETE",
        "true,  none,     false, 139, false, INCOMPLETE",
        "true,  finished, false, 1,   false, FAILED",
        "true,  open,     false, 139, false, FAILED",
        "true,  none,     true,  4,   false, NOT_RUN",
        "true,  none,     true,  0,   false, PASSED",
        "true,  finished, true,  0,   false, PASSED",
        "true,  finished, false, 143, true,  STOPPED",
        "true,  none,     false, 0,   true,  STOPPED",
    )
    fun `a report without its end is incomplete, unless the run says more by itself`(
        run: Boolean,
        test: String,
        ended: Boolean,
        exit: Int,
        stopped: Boolean,
        expected: String,
    ) {
        val lines =
            listOfNotNull(
                line("run").takeIf { run },
                started().takeIf { test != "none" },
                finished().takeIf { test == "finished" },
                line("ended").takeIf { ended },
            )

        val replay = Replay(lines, exit, stopped)

        val status =
            when (expected) {
                "INCOMPLETE" -> INCOMPLETE
                "NOT_RUN" -> NOT_RUN
                "FAILED" -> TestRunStatus.Failed(exit)
                "STOPPED" -> TestRunStatus.Stopped
                else -> TestRunStatus.Passed
            }
        assertEquals(status, replay.status)
        // What arrived stays: a test that was still running crashed, unless the run was stopped.
        assertEquals(if (test == "finished") 1 else 0, replay.counts.first)
        assertEquals(if (test == "open") 1 else 0, replay.counts.second)
    }

    @ParameterizedTest
    @CsvSource(
        // the collected entries, the tests that finished, exit code, the status
        "t.py:2,          2, 0, PASSED",
        "t.py:2,          2, 1, FAILED",
        "t.py:2,          1, 0, INCOMPLETE",
        "t.py:2 unknown:1, 2, 0, INCOMPLETE",
        "t.py:2 u.py:null, 2, 0, INCOMPLETE",
        "t.py:2 u.py:1,    2, 0, INCOMPLETE",
        "'',              2, 0, INCOMPLETE",
    )
    fun `without its end a report is whole when every collected test has finished`(
        collected: String,
        tests: Int,
        exit: Int,
        expected: String,
    ) {
        val entries =
            collected.split(" ").filter { it.isNotEmpty() }.joinToString(",") {
                val (file, count) = it.split(":")
                val path = if (file == "unknown") "null" else "\"/w/project/$file\""
                """{"file":$path,"tests":$count}"""
            }
        val finished =
            listOf("test_a", "test_b").take(tests).flatMap {
                listOf(started(id = "t.py::$it", names = """["$it"]"""), finished(id = "t.py::$it"))
            }

        val replay = Replay(listOf(line("run"), line("collected", """"files":[$entries]""")) + finished, exit)

        val status =
            when (expected) {
                "INCOMPLETE" -> INCOMPLETE
                "FAILED" -> TestRunStatus.Failed(exit)
                else -> TestRunStatus.Passed
            }
        assertEquals(status, replay.status)
        assertEquals(tests, replay.counts.first)
    }

    // --- collection

    @Test
    fun `broken files are crashed suites, and one message names them all`() {
        val replay = Replay(recording("collect"), 2)

        assertEquals(listOf("test_import.py CRASHED", "test_syntax.py CRASHED"), replay.tree())
        assertEquals(
            failedBuild("Collection failed", "Could not collect test_import.py, test_syntax.py."),
            replay.status,
        )
        assertEquals(1, replay.events.filterIsInstance<BuildFailed>().size)
    }

    @Test
    fun `with xdist the good files run beside the broken ones`() {
        val replay = Replay(recording("xdist-collect"), 1)

        assertEquals(
            listOf("test_import.py CRASHED", "test_syntax.py CRASHED", "test_good.py PASSED", "  test_good PASSED"),
            replay.tree(),
        )
        assertEquals("Collection failed", (replay.status as TestRunStatus.BuildFailed).headline)
        assertEquals(Triple(1, 0, 0), replay.counts)
    }

    @Test
    fun `a skipped module is not in the tree`() {
        val replay = Replay(recording("modskip"), 0)

        assertEquals(listOf("test_good.py PASSED", "  test_good PASSED"), replay.tree())
        assertEquals(TestRunStatus.Passed, replay.status)
    }

    // --- tests

    @Test
    fun `classes are modules, and the cases of a test stand under its name`() {
        val replay =
            Replay(
                listOf(
                    line("run"),
                    started(names = """["TestA","test_a"]""", more = ""","param":"1::[2]\n""""),
                    finished(),
                ),
                0,
            )

        assertEquals(
            listOf("t.py PASSED", "  TestA PASSED", "    test_a PASSED", "      [1::[2]\n] PASSED"),
            replay.tree(),
        )
        assertEquals(
            TestId("t.py", "TestA::test_a[1::[2]\n]"),
            idOf(replay),
        )
    }

    private fun idOf(replay: Replay) =
        replay.events
            .filterIsInstance<TestStarted>()
            .single()
            .id

    @Test
    fun `an empty parameter is a case of its own`() {
        val replay = Replay(listOf(started(more = ""","param":"""""), finished()), 0)

        assertEquals(TestId("t.py", "test_a[]"), idOf(replay))
        assertEquals(
            listOf("test_a", "[]"),
            replay.events
                .filterIsInstance<TestStarted>()
                .single()
                .path,
        )
    }

    @ParameterizedTest
    @CsvSource(
        "/w/project/sub/t.py,  sub/t.py",
        "/w/project/t.py,      t.py",
        "/w/projectx/t.py,     /w/projectx/t.py",
        "/elsewhere/t.py,      /elsewhere/t.py",
    )
    fun `the suite is the file relative to the working folder, absolute outside of it`(
        file: String,
        suite: String,
    ) {
        val replay = Replay(listOf(started(file = file)), 1)

        assertEquals(SuiteStarted(suite, suite), replay.events.first())
    }

    @Test
    fun `what the request needs of a test is kept, with its path and its line`() {
        val replay = Replay(recording("basic"), 1)

        assertEquals(
            ReportedTest(
                FOLDER.resolve("tests/test_basic.py"),
                listOf("TestInherits", "test_inherited"),
                null,
                FOLDER.resolve("tests/base.py"),
                1,
            ),
            replay.tests[TestId("tests/test_basic.py", "TestInherits::test_inherited")],
        )
    }

    @Test
    fun `the settings of the first session are kept, whatever a later one says`() {
        val first =
            line("session", """"inifile":"/w/pytest.ini","rootdir":"/w","confcutdir":"/w"""")
        val forced = line("session", """"inifile":"/dev/null","rootdir":"/o","confcutdir":null""")
        val tests = Replay(listOf(first, forced), 0).tests

        assertEquals(RunSettings(Path.of("/w/pytest.ini"), Path.of("/w"), Path.of("/w")), tests.settings)
        Replay(listOf(forced), 0, tests = tests)
        assertEquals(Path.of("/w"), tests.settings?.rootdir)
    }

    @Test
    fun `a session without a config has none, one without a rootdir says nothing`() {
        val none = line("session", """"inifile":null,"rootdir":"/w","confcutdir":null""")

        assertEquals(RunSettings(null, Path.of("/w"), null), Replay(listOf(none), 0).tests.settings)
        assertNull(Replay(listOf(line("session", """"rootdir":"w"""")), 0).tests.settings)
    }

    @Test
    fun `the path comes with the start, the duration with the end`() {
        val replay = Replay(listOf(started(), finished(more = ""","duration":0.25""")), 0)

        val events = replay.events
        assertEquals(TestStarted(id, listOf("test_a")), events[1])
        assertEquals(TestFinished(id, dev.sluide.testruns.TestStatus.PASSED, duration = 0.25.seconds), events[2])
    }

    @ParameterizedTest
    @CsvSource(
        "passed,  ,            PASSED,  ",
        "skipped, why not,     IGNORED, why not",
        "skipped, ,            IGNORED, ",
        "xfailed, broken,      IGNORED, xfail: broken",
        "xfailed, '',          IGNORED, xfail",
        "xpassed, maybe,       PASSED,  xpass",
        "crashed, ,            FAILED,  worker crashed",
        "failed,  ,            FAILED,  ",
    )
    fun `each outcome has its status and detail`(
        outcome: String,
        reason: String?,
        status: String,
        detail: String?,
    ) {
        val more = reason?.let { ""","reason":"$it"""" }.orEmpty()

        val replay = Replay(listOf(started(), finished(outcome = outcome, more = more)), 1)

        val finished = replay.events.filterIsInstance<TestFinished>().single()
        assertEquals(status, finished.status.name)
        assertEquals(detail, finished.detail)
    }

    @ParameterizedTest
    @CsvSource(
        "setup,          error in setup",
        "teardown,       error in teardown",
        "call teardown,  error in teardown",
        "setup teardown, error in setup and teardown",
        "call,           ",
    )
    fun `a failure of a fixture says in which phase`(
        phases: String,
        detail: String?,
    ) {
        val failures = phases.split(" ").joinToString(",") { """{"phase":"$it","text":"boom"}""" }

        val replay = Replay(listOf(started(), finished(outcome = "failed", more = ""","failures":[$failures]""")), 1)

        assertEquals(
            detail,
            replay.events
                .filterIsInstance<TestFinished>()
                .single()
                .detail,
        )
    }

    @Test
    fun `a test's output is its failures, its subtests and its captured sections`() {
        val more =
            ""","failures":[{"phase":"call","text":"assert 0\n"}],""" +
                """"subtests":[{"label":"[m] (i=1)","outcome":"failed","text":"E boom","output":""" +
                """[{"title":"Captured stdout call","text":"sub\n"}]}],""" +
                """"output":[{"title":"Captured stderr call","text":"err\n"},{"title":"3 more subtests left out","text":""}]"""

        val replay = Replay(listOf(started(), finished(outcome = "failed", more = more)), 1)

        assertEquals(
            "assert 0\n\nsubtest [m] (i=1): failed\nE boom\n--- Captured stdout call ---\nsub\n\n" +
                "--- Captured stderr call ---\nerr\n\n--- 3 more subtests left out ---",
            replay.state.outputOf(id),
        )
    }

    @Test
    fun `a test without output says nothing`() {
        val replay = Replay(listOf(started(), finished()), 0)

        assertTrue(replay.events.none { it is TestOutput })
    }

    @Test
    fun `the recorded errors name their phases and subtests reach the output`() {
        val errors = Replay(recording("errors"), 1)
        assertEquals(
            listOf("error in setup", "error in teardown", "error in teardown", "error in teardown", "error in setup"),
            errors.events
                .filterIsInstance<TestFinished>()
                .mapNotNull { it.detail }
                .filter { it.startsWith("error") },
        )
        val unit = Replay(recording("unit"), 1)
        assertTrue(
            "subtest [msg] (i=1): failed" in unit.state.outputOf(TestId("test_unit.py", "Arithmetic::test_subtests")),
        )
    }

    @Test
    fun `skips and expected failures say why`() {
        val replay = Replay(recording("skips"), 1)

        val details = replay.tree().filter { "IGNORED" in it }.joinToString("\n")
        assertTrue("(why not)" in details && "(xfail: " in details && "(xfail)" in details, details)
        assertTrue(replay.tree().any { "(xpass)" in it })
    }

    @Test
    fun `a dead worker's test failed and the run went on`() {
        val replay = Replay(recording("xdist-crash-exit"), 1)

        assertTrue("  test_exits FAILED (worker crashed)" in replay.tree(), replay.tree().joinToString("\n"))
        assertEquals(Triple(2, 1, 0), replay.counts)
    }

    @Test
    fun `after pytest exit the open tests are ignored`() {
        val replay = Replay(recording("pytest-exit"), 7)

        assertEquals(listOf("test_a.py IGNORED", "  test_a IGNORED (pytest.exit())"), replay.tree())
        assertEquals(TestRunStatus.Failed(7), replay.status)
    }

    // --- suites

    @Test
    fun `a suite ends when the collected tests of its file have`() {
        val events = Replay(recording("xdist"), 1).events

        val ends = events.indices.filter { events[it] is SuiteFinished }
        assertEquals(3, ends.size)
        // test_a's end comes before test_c starts, so not only at the run's end.
        val first = events.indexOf(SuiteFinished("test_a.py"))
        assertTrue(first in 0..<events.indexOf(SuiteStarted("test_c.py", "test_c.py")))
        assertEquals(4, events.take(first).filterIsInstance<TestFinished>().count { it.id.suite == "test_a.py" })
    }

    @ParameterizedTest
    @CsvSource(
        "stop-first,      1,   false, test_x.py FAILED",
        "xdist-stop-first, 2,  false, test_a.py FAILED",
        "crash-exit,      3,   false, test_exit.py FAILED",
        "slow-SIGTERM,    143, true,  test_slow.py STOPPED",
    )
    fun `a suite whose tests did not all run is what the engine makes of it`(
        name: String,
        exit: Int,
        stopped: Boolean,
        suite: String,
    ) {
        val replay = Replay(recording(name), exit, stopped)

        assertTrue(suite in replay.tree(), replay.tree().joinToString("\n"))
    }

    @Test
    fun `a stopped file whose finished tests all passed does not show as passed`() {
        // Stopped between its first test and its second.
        val lines = recording("slow-SIGTERM").dropLast(1)

        val replay = Replay(lines, 143, stopped = true)

        assertEquals(listOf("test_slow.py STOPPED", "  test_quick PASSED"), replay.tree())
    }

    // --- collection errors beside tests that run

    @ParameterizedTest
    @CsvSource("collect-class", "collect-class-xdist")
    fun `a file of which one class cannot be collected is crashed, however its other tests end`(name: String) {
        val replay = Replay(recording(name), 1)

        assertEquals("test_c.py CRASHED", replay.tree().first(), replay.tree().joinToString("\n"))
        assertEquals(2, replay.counts.first)
        assertEquals(failedBuild("Collection failed", "Could not collect test_c.py."), replay.status)
        assertEquals(1, replay.events.filterIsInstance<BuildFailed>().size)
    }

    // --- tries

    @Test
    fun `a started test starts once`() {
        val events = Replay(recording("rerunfailures"), 1).events

        assertEquals(1, events.filterIsInstance<TestStarted>().count { it.id.name == "test_flaky" })
    }

    @Test
    fun `a second run event starts over and nothing of the first try is left`() {
        val replay = Replay(recording("rerun-gone-case"), 0)

        assertEquals(TestRunStatus.Passed, replay.status)
        assertEquals(listOf("test_p.py PASSED", "  test_p PASSED", "    [1] PASSED", "    [2] PASSED"), replay.tree())
    }

    @Test
    fun `a broken file of the first try is forgotten with it`() {
        val broken = line("collectionFailed", """"id":"b.py","file":"/w/project/b.py","text":"x"""")
        val lines =
            listOf(
                line("run"),
                broken,
                line("collected", """"files":[]"""),
                line("ended", """"exitCode":4"""),
                line("run"),
                started(),
                finished(),
                line("ended"),
            )

        val replay = Replay(lines, 0)

        assertEquals(TestRunStatus.Passed, replay.status)
        assertEquals(listOf("t.py PASSED", "  test_a PASSED"), replay.tree())
    }

    @Test
    fun `the first try's tests and suites do not count for the second`() {
        val collected = line("collected", """"files":[{"file":"/w/project/t.py","tests":1}]""")
        val lines = listOf(line("run"), collected, line("run"), collected, started(), finished())

        val events = Replay(lines, 0).events

        assertEquals(1, events.count { it == SuiteFinished("t.py") })
    }

    // --- which test and which suite

    @Test
    fun `the node id says which of the open tests ended`() {
        val lines =
            listOf(
                started(),
                started(id = "t.py::test_b", names = """["test_b"]""", more = ""","line":0"""),
                finished(id = "t.py::test_b"),
            )

        val replay = Replay(lines, 1)

        assertEquals(listOf("test_b"), replay.events.filterIsInstance<TestFinished>().map { it.id.name })
        assertEquals(0, replay.tests[TestId("t.py", "test_b")]?.line)
    }

    @Test
    fun `an outcome the parser does not know leaves the test open`() {
        val none = line("finished", """"id":"t.py::test_a"""")
        val lines = listOf(started(), finished(outcome = "exploded"), none, finished(outcome = "skipped"))

        val replay = Replay(lines, 0)

        assertEquals(
            "IGNORED",
            replay.events
                .filterIsInstance<TestFinished>()
                .single()
                .status.name,
        )
    }

    @Test
    fun `a test that ended is not among the open ones that pytest exit leaves`() {
        val exit = line("interrupted", """"type":"Exit"""")

        val replay = Replay(listOf(started(), finished(), exit), 7)

        assertEquals(
            "PASSED",
            replay.events
                .filterIsInstance<TestFinished>()
                .single()
                .status.name,
        )
    }

    @Test
    fun `the counts of one file add up, and its suite ends once`() {
        val entry = """{"file":"/w/project/t.py","tests":1}"""
        val lines =
            listOf(
                line("collected", """"files":[$entry,$entry]"""),
                started(),
                finished(),
                started(id = "t.py::test_b", names = """["test_b"]"""),
                finished(id = "t.py::test_b"),
                started(),
                finished(),
            )

        val events = Replay(lines, 0).events

        val end = events.indexOf(SuiteFinished("t.py"))
        assertEquals(2, events.take(end).filterIsInstance<TestFinished>().size)
        assertEquals(1, events.count { it is SuiteFinished })
    }

    @Test
    fun `files that all could not be collected are reported at the end`() {
        val broken = line("collectionFailed", """"file":"/w/project/b.py"""")

        val replay = Replay(listOf(broken, line("collected", """"files":[]""")), 2)

        assertEquals(listOf("b.py CRASHED"), replay.tree())
        assertEquals("Collection failed", (replay.status as TestRunStatus.BuildFailed).headline)
    }

    @Test
    fun `a missing pytest is the one thing the run says`() {
        val events = Replay(recording("pytest-missing"), 1).events

        assertEquals(1, events.size, events.toString())
    }

    @Test
    fun `the output of pytest is the log's alone`() {
        assertEquals(emptyList(), PytestReportParser(FOLDER, ".venv", ReportedTests()).line("1 passed"))
    }

    @ParameterizedTest
    @CsvSource("0, 0.0", "0.5, 0.5")
    fun `a duration of nothing is a duration`(
        duration: String,
        seconds: Double,
    ) {
        val replay = Replay(listOf(started(), finished(more = ""","duration":$duration""")), 0)

        assertEquals(
            seconds.seconds,
            replay.events
                .filterIsInstance<TestFinished>()
                .single()
                .duration,
        )
    }

    @ParameterizedTest
    @CsvSource("-1", "1.5", "99999999999")
    fun `a line that is none is left out`(number: String) {
        val replay = Replay(listOf(started(more = ""","line":$number""")), 1)

        assertNull(replay.tests[id]?.line)
    }

    @Test
    fun `as many names as a tree can hold are taken`() {
        val names = List(100) { "\"n\"" }.joinToString(",", "[", "]")

        val replay = Replay(listOf(started(names = names)), 1)

        assertEquals(
            100,
            replay.events
                .filterIsInstance<TestStarted>()
                .single()
                .path
                ?.size,
        )
    }

    @Test
    fun `entries of the output that lack their parts are left out`() {
        val more =
            ""","failures":{"a":{"phase":"setup","text":"not a list"}},""" +
                """"subtests":[{"text":"no label"},{"label":"[a]","text":"","output":[{"title":"of a"}]},""" +
                """{"label":"[b]","outcome":"skipped"}],""" +
                """"output":[{"text":"no title"},{"title":"empty"}]"""

        val replay = Replay(listOf(started(), finished(outcome = "failed", more = more)), 1)

        assertEquals("subtest [a]: \n--- of a ---\n\nsubtest [b]: skipped\n\n--- empty ---", replay.state.outputOf(id))
        assertNull(
            replay.events
                .filterIsInstance<TestFinished>()
                .single()
                .detail,
        )
    }

    private companion object {
        @JvmStatic
        fun headlines() =
            listOf(
                Arguments.of(
                    "pytest-missing",
                    1,
                    failedBuild("pytest is not installed for .venv", "pytest is not installed for .venv."),
                ),
                Arguments.of("pytest-broken", 1, NOT_RUN),
                Arguments.of("conftest-error", 4, NOT_RUN),
                Arguments.of("bad-option", 4, NOT_RUN),
                Arguments.of("missing-node", 4, NOT_RUN),
            )
    }
}
