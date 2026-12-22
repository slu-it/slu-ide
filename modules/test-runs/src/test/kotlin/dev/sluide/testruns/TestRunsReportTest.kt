package dev.sluide.testruns

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.testruns.process.FakeTestProcess
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.appendText
import kotlin.io.path.createDirectory
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The report file of a run ([TestRunRequest.reportVariable]); how it is read: `ReportFileTest`, `ReportLinesTest`. */
internal class TestRunsReportTest {
    /** Records what it was given; `ok <name>` in the report is a passed test of suite `s`, `esc` has escapes in all texts. */
    private inner class ReportParser : TestOutputParser {
        override fun line(line: String): List<TestEvent> {
            parsed += "line $line"
            return if (line == "esc") escaped() else emptyList()
        }

        override fun report(line: String): List<TestEvent> {
            parsed += "report $line"
            return when {
                line == "esc" -> escaped()
                line.startsWith("start ") -> listOf(TestEvent.TestStarted(TestId("s", line.drop(6))))
                line.startsWith("ok ") -> listOf(TestEvent.TestFinished(TestId("s", line.drop(3)), TestStatus.PASSED))
                else -> emptyList()
            }
        }

        override fun ended(exitCode: Int): List<TestEvent> {
            parsed += "ended $exitCode"
            return if (exitCode == ESCAPED_END) escaped() else emptyList()
        }
    }

    private fun red(text: String) = "\u001B[31m$text\u001B[0m"

    /** Every kind of event, with escapes in each text of it; the ids hold them too. */
    private fun escaped(): List<TestEvent> {
        val done = TestId(red("s"), red("done"))
        return listOf(
            TestEvent.SuiteStarted(red("s"), red("test_a.py")),
            TestEvent.TestFinished(done, TestStatus.PASSED, red("xpass"), listOf(red("group"), red("done"))),
            TestEvent.TestOutput(done, "${red("one")}\n${red("two")}"),
            TestEvent.TestStarted(TestId(red("s"), red("open")), listOf(red("open"))),
            TestEvent.BuildFailed(red("test_b.py"), red("Collection failed")),
        )
    }

    @TempDir
    lateinit var dir: Path

    /** The steps posted to the JavaFX thread; the test thread runs them. */
    private val fx = LinkedBlockingQueue<Runnable>()
    private val environments = mutableListOf<Map<String, String>>()
    private val processes = mutableListOf<FakeTestProcess>()
    private var nextProcess: () -> FakeTestProcess = { FakeTestProcess() }
    private val parsed = mutableListOf<String>()
    private val threads = CopyOnWriteArrayList<String>()

    private val runs by lazy {
        TestRuns(BackgroundTasks.forTests {}, mapOf("HOME" to "/home/u")).apply {
            reportParent = dir
            reportInterval = 5.milliseconds
            startProcess = { _, _, environment ->
                environments += environment
                nextProcess().also { processes += it }
            }
            dispatch = { fx.put(it) }
            startThread = { name, task ->
                threads += name
                Thread.ofVirtual().name(name).start(task)
            }
            confirmStop = { true }
        }
    }

    @AfterEach
    fun endProcesses() =
        processes.forEach {
            it.close()
            it.exit(0)
        }

    private fun request(
        reportVariable: String? = "REPORT",
        commandLine: String = "pytest",
        environment: Map<String, String> = mapOf("REPORT" to "of the request"),
        parser: () -> TestOutputParser = { ReportParser() },
    ) = TestRunRequest(
        label = "pytest",
        folder = dir,
        commandLine = commandLine,
        environment = environment,
        unsavedRoot = dir,
        parser = parser,
        rerunFailed = null,
        navigate = null,
        resolveLink = { null },
        reportVariable = reportVariable,
    )

    /** Runs the posted steps until [condition] holds. */
    private fun runFxUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) fail("timed out; parsed so far: $parsed")
            fx.poll(50, TimeUnit.MILLISECONDS)?.run()
        }
    }

    /** The report file of the last run. */
    private fun report() = Path.of(environments.last()["REPORT"] ?: fail("no REPORT in ${environments.last()}"))

    private fun finish(exitCode: Int = 0) {
        processes.last().apply {
            close()
            exit(exitCode)
        }
        runFxUntil { !runs.running.get() }
    }

    private fun state() = runs.state.get()

    private fun startFailing(error: Exception) {
        runs.startProcess = { _, _, environment ->
            environments += environment
            throw error
        }
        runs.run(request(), null)
    }

    @Test
    fun `each run and rerun gives its command a new empty report file, whatever the request's variables say`() {
        val sizes = mutableListOf<Long>()
        nextProcess = {
            sizes += report().fileSize()
            FakeTestProcess()
        }

        runs.run(request(), null)
        val first = report()
        first.appendText("ok a\n")
        finish()
        runs.rerun()

        assertTrue(first.isAbsolute)
        assertNotEquals(first, report())
        assertNotEquals(first.parent, report().parent)
        assertEquals(listOf(0L, 0L), sizes)
        assertEquals("/home/u", environments.last()["HOME"])
    }

    @Test
    fun `report lines reach the parser and the results while the command runs, but not the log`() {
        runs.run(request(), null)

        report().appendText("ok a\nstart m::b\nnote\n")
        runFxUntil { parsed.size == 3 }

        assertEquals(listOf("report ok a", "report start m::b", "report note"), parsed)
        assertEquals(
            listOf("m", "a"),
            state()
                .suites
                .single()
                .children
                .map { it.label },
        )
        assertEquals(1, state().passed.get())
        assertEquals(
            TestNodeStatus.PASSED,
            state()
                .test(TestId("s", "a"))
                ?.status
                ?.get(),
        )
        assertEquals(emptyList(), state().log)
    }

    @Test
    fun `the end waits for the report though the output was read, then comes after its last line`() {
        val held = LinkedBlockingQueue<Runnable>()
        val start = runs.startThread
        // As when the reader is behind: it reads nothing until the test lets it.
        runs.startThread = { name, task -> if (name == "Test run report") held.put(task) else start(name, task) }
        runs.reportInterval = 1.hours
        runs.run(request(), null)
        report().appendText("ok a\nok b\n")
        processes.single().print("printed\n")
        processes.single().close()
        processes.single().exit(3)
        runFxUntil { "line printed" in parsed }

        // No signal shows that the end waits: without the wait it comes at once.
        val early = fx.poll(300, TimeUnit.MILLISECONDS)
        assertNull(early, "nothing ends while the report is unread")
        assertTrue(runs.running.get())
        start("reader", held.take())
        runFxUntil { !runs.running.get() }

        assertEquals(listOf("line printed", "report ok a", "report ok b", "ended 3"), parsed)
        assertEquals(2, state().passed.get())
    }

    @Test
    fun `the report is read on only at its interval, and at the end`() {
        runs.reportInterval = 1.hours
        runs.run(request(), null)
        report().appendText("ok a\n")

        // No signal shows that nothing is read: a read without the pause would come at once.
        assertNull(fx.poll(300, TimeUnit.MILLISECONDS))

        finish()
        assertEquals(listOf("report ok a", "ended 0"), parsed)
    }

    @Test
    fun `a parser that reads only the output gets a report's lines without an effect`() {
        runs.run(request(parser = { ScriptedParser() }), null)
        report().appendText("ok s a\n")
        processes.single().print("ok s b\n")

        finish()

        assertEquals(
            listOf("b"),
            state()
                .suites
                .single()
                .children
                .map { it.label },
        )
        assertEquals(TestRunStatus.Passed, state().status.get())
    }

    @Test
    fun `without a variable there is no report file and no thread for one`() {
        runs.run(request(reportVariable = null, environment = emptyMap()), null)

        assertEquals(mapOf("HOME" to "/home/u"), environments.single())
        assertEquals(emptyList(), dir.listDirectoryEntries())
        assertEquals(listOf("Test run output", "Test run end"), threads)
        finish()
        assertEquals(listOf("ended 0"), parsed)
    }

    @Test
    fun `the report's folder is gone once the run ended or was stopped`() {
        runs.run(request(), null)
        assertTrue(report().exists())
        finish()
        assertEquals(emptyList(), dir.listDirectoryEntries())

        runs.run(request(), null)
        assertTrue(report().exists())
        runs.stop()
        runFxUntil { !runs.running.get() }
        assertEquals(emptyList(), dir.listDirectoryEntries())
    }

    @Test
    fun `the report's folder is gone when the command could not start`() {
        startFailing(IOException("no shell"))

        assertTrue(report().isAbsolute)
        assertEquals(TestRunStatus.CouldNotStart("no shell"), state().status.get())
        assertEquals(emptyList(), dir.listDirectoryEntries())
    }

    @Test
    fun `closing the window removes the report's folder at once, as the app may quit before the command ended`() {
        nextProcess = { FakeTestProcess(onStop = {}) }
        runs.run(request(), null)
        assertTrue(report().exists())

        runs.close()

        assertEquals(emptyList(), dir.listDirectoryEntries())
        finish()
        assertEquals(TestRunStatus.Stopped, state().status.get())
    }

    @Test
    fun `closing the window also removes the folder of a run stopped for the next one that has not ended yet`() {
        nextProcess = { FakeTestProcess(onStop = {}) }
        runs.run(request(), null)
        runs.run(request(), null)
        assertEquals(2, dir.listDirectoryEntries().size)

        runs.close()

        assertEquals(emptyList(), dir.listDirectoryEntries())
    }

    @Test
    fun `an ended run is forgotten, so closing the window touches nothing at its folder's old path`() {
        runs.run(request(), null)
        val old = report().parent
        finish()
        // As another program may take the free name.
        old.createDirectory()

        runs.close()

        assertTrue(old.exists())
    }

    @Test
    fun `a run whose report file cannot be created says so and starts nothing`() {
        runs.reportParent = dir.resolve("gone")

        runs.run(request(), null)

        val status = state().status.get()
        assertTrue(
            status is TestRunStatus.CouldNotStart &&
                status.message.startsWith("Cannot create a report file in $dir/gone"),
            "$status",
        )
        assertEquals(emptyList(), processes)
        assertFalse(runs.running.get())
    }

    @Test
    fun `late report lines of a run stopped for the next one stay out of the new one`() {
        nextProcess = { FakeTestProcess(onStop = {}) }
        runs.run(request(), null)
        val first = state()
        val firstReport = report()
        runs.run(request(), null)
        val second = state()

        firstReport.appendText("ok late\n")
        processes.first().apply {
            close()
            exit(143)
        }
        runFxUntil { first.status.get() == TestRunStatus.Stopped }

        assertEquals(1, first.passed.get())
        assertEquals(emptyList(), second.suites)
        assertEquals(0, second.passed.get())
        assertEquals(TestRunStatus.Running, second.status.get())
        assertTrue(report().exists(), "the running one keeps its file")
    }

    @Test
    fun `texts of a report's events lose their escape sequences, ids and the output's events keep them`() {
        runs.run(request(), null)
        report().appendText("esc\n")
        runFxUntil { parsed.isNotEmpty() }

        val suite = state().suites.single()
        val done = checkNotNull(state().test(TestId(red("s"), red("done"))))
        val open = checkNotNull(state().test(TestId(red("s"), red("open"))))
        assertEquals(red("s"), suite.suite)
        assertEquals("test_a.py", suite.label)
        assertEquals(listOf("group", "open"), suite.children.map { it.label })
        assertEquals("done", done.label)
        assertEquals("xpass", done.detail.get())
        assertEquals("one\ntwo", done.output.get())
        assertEquals("open", open.label)
        finish()
        assertEquals(TestRunStatus.BuildFailed("test_b.py", "Collection failed"), state().status.get())

        runs.run(request(), null)
        processes.last().print("esc\n")
        runFxUntil { state().suites.isNotEmpty() }
        assertEquals(red("test_a.py"), state().suites.single().label)
    }

    @Test
    fun `texts a parser kept for the end lose their escape sequences too`() {
        runs.run(request(), null)

        finish(ESCAPED_END)

        val done = checkNotNull(state().test(TestId(red("s"), red("done"))))
        assertEquals("test_a.py", state().suites.single().label)
        assertEquals(listOf("done", "xpass", "one\ntwo"), listOf(done.label, done.detail.get(), done.output.get()))
        assertEquals(TestRunStatus.BuildFailed("test_b.py", "Collection failed"), state().status.get())
    }

    @Test
    fun `a real command writes its report through the variable`() {
        // /bin/sh as the login shell, with a home of its own: no startup file of the user's runs.
        val realRuns =
            TestRuns(BackgroundTasks.forTests {}, System.getenv()).apply {
                dispatch = { fx.put(it) }
                reportParent = dir
            }
        val environment = mapOf("SHELL" to "/bin/sh", "HOME" to dir.toString())

        realRuns.run(
            request(
                commandLine = "echo 'ok a' >> \"\$REPORT\"; echo 'ok b' >> \"\$REPORT\"; echo printed",
                environment = environment,
            ),
            null,
        )
        runFxUntil { !realRuns.running.get() }

        val state = realRuns.state.get()
        assertEquals(listOf("report ok a", "report ok b"), parsed.filter { it.startsWith("report") })
        assertEquals("ended 0", parsed.last())
        assertEquals(TestRunStatus.Passed, state.status.get())
        assertEquals(2, state.passed.get())
        assertTrue("printed" in state.log && state.log.none { it.startsWith("ok ") }, "${state.log}")
    }

    @Test
    fun `report files are in the temp folder and read every 50 ms`() {
        val windowRuns = TestRuns(BackgroundTasks.forTests {})

        assertEquals(Path.of(System.getProperty("java.io.tmpdir")), windowRuns.reportParent)
        assertEquals(50.milliseconds, windowRuns.reportInterval)
    }

    private companion object {
        /** The exit code at which the parser returns its events with escapes at the end. */
        const val ESCAPED_END = 5
    }
}
