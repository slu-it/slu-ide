package dev.sluide.testruns

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.testruns.process.FakeTestProcess
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class TestRunsTest {
    private data class Start(
        val commandLine: String,
        val folder: Path,
        val environment: Map<String, String>,
    )

    /** Reads `ok <name>` and `fail <name>` as results of suite `s`, and records what it was given. */
    private inner class FakeParser : TestOutputParser {
        override fun line(line: String): List<TestEvent> {
            parsed += line
            val (word, name) = line.split(" ", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            return when (word) {
                "ok" -> listOf(TestEvent.TestFinished(TestId("s", name), TestStatus.PASSED))
                "fail" -> listOf(TestEvent.TestFinished(TestId("s", name), TestStatus.FAILED))
                else -> emptyList()
            }
        }

        override fun ended(exitCode: Int): List<TestEvent> {
            parsed += "ended $exitCode"
            // 134: as an abort ends a test binary.
            return listOf(TestEvent.SuiteFinished("s", crashed = exitCode == 134))
        }
    }

    private val folder = Path.of("/work/demo")

    /** The steps posted to the JavaFX thread; the test thread runs them. */
    private val fx = LinkedBlockingQueue<Runnable>()
    private val taskLog = CopyOnWriteArrayList<String>()
    private val tasks = BackgroundTasks.forTests { taskLog += it }
    private val starts = mutableListOf<Start>()
    private val processes = mutableListOf<FakeTestProcess>()
    private var nextProcess: () -> FakeTestProcess = { FakeTestProcess() }
    private val parsed = mutableListOf<String>()
    private var parsers = 0
    private val calls = mutableListOf<String>()

    private val runs =
        TestRuns(tasks, mapOf("HOME" to "/home/u", "CARGO_TERM_COLOR" to "auto")).apply {
            startProcess = { commandLine, folder, environment ->
                starts += Start(commandLine, folder, environment)
                nextProcess().also { processes += it }
            }
            dispatch = { fx.put(it) }
            startThread = { name, task -> Thread.ofVirtual().name(name).start(task) }
            askUnsaved = { question, verb, _ ->
                calls += "unsaved: $question ($verb)"
                UnsavedAnswer.CANCEL
            }
            confirmStop = { question ->
                calls += "stop: $question"
                false
            }
            openTab = { side -> calls += "open $side" }
        }

    private fun request(
        label: String = "cargo test a",
        rerunFailed: ((List<TestId>) -> TestRunRequest)? = null,
    ): TestRunRequest =
        TestRunRequest(
            label = label,
            folder = folder,
            commandLine = "$label --show-output",
            environment = mapOf("CARGO_TERM_COLOR" to "never"),
            unsavedRoot = folder,
            parser = {
                parsers++
                FakeParser()
            },
            rerunFailed = rerunFailed,
            navigate = null,
            resolveLink = { null },
        )

    /** Runs the posted steps until [condition] holds. */
    private fun runFxUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) fail("timed out; parsed so far: $parsed")
            fx.poll(50, TimeUnit.MILLISECONDS)?.run()
        }
    }

    /** Lets the last process print [output] and end with [exitCode], and waits until the run ended. */
    private fun finish(
        output: String = "",
        exitCode: Int = 0,
    ) {
        val process = processes.lastOrNull() ?: fail("no process started")
        process.print(output)
        process.close()
        process.exit(exitCode)
        runFxUntil { parsed.lastOrNull() == "ended $exitCode" }
    }

    @Test
    fun `a run starts its command in its folder with Thoreau's environment plus its own, which wins`() {
        runs.run(request(), SourceSide.LEFT)

        assertEquals(
            listOf(
                Start(
                    "cargo test a --show-output",
                    folder,
                    mapOf("HOME" to "/home/u", "CARGO_TERM_COLOR" to "never"),
                ),
            ),
            starts,
        )
        assertEquals(listOf("open LEFT"), calls)
        assertTrue(runs.running.get())
        assertEquals("cargo test a", runs.state.get().label)
        assertEquals(
            TestRunStatus.Running,
            runs.state
                .get()
                .status
                .get(),
        )
    }

    @Test
    fun `output reaches the parser and the log in order, then the parser's end with the exit code`() {
        runs.run(request(), null)

        finish("ok a\nfail b\nnote\n", exitCode = 101)

        assertEquals(listOf("ok a", "fail b", "note", "ended 101"), parsed)
        assertEquals(listOf("ok a", "fail b", "note"), runs.state.get().log)
        assertEquals(listOf(TestId("s", "b")), runs.state.get().failedTests())
        assertEquals(
            TestRunStatus.Failed(101),
            runs.state
                .get()
                .status
                .get(),
        )
        assertFalse(runs.running.get())
    }

    @Test
    fun `lines the reader is still behind on when the command ends still count`() {
        runs.run(request(), null)
        val process = processes.single()

        process.exit(0)
        // The reader gets them 300 ms after the end, within the 2 s it is waited for; the end comes after them.
        Thread.sleep(300)
        process.print("ok late\n")
        process.close()
        runFxUntil { !runs.running.get() }

        assertEquals(listOf("ok late", "ended 0"), parsed)
    }

    @Test
    fun `the shown state carries its run's request, also after a stop for the next run, and none after clearing`() {
        runs.confirmStop = { true }
        assertNull(runs.state.get().request)
        val first = request("cargo test a")
        runs.run(first, null)
        val firstState = runs.state.get()
        assertSame(first, firstState.request)

        val second = request("cargo test b")
        runs.run(second, null)
        // The stopped run ends after the next one started, into its own state.
        runFxUntil { firstState.status.get() == TestRunStatus.Stopped }
        assertSame(second, runs.state.get().request)

        runs.clear()
        assertNull(runs.state.get().request)
    }

    @Test
    fun `a run that exits with 0 without a failed test passes`() {
        runs.run(request(), null)

        finish("ok a\n")

        assertEquals(
            TestRunStatus.Passed,
            runs.state
                .get()
                .status
                .get(),
        )
    }

    @Test
    fun `the events of the parser's end reach the state`() {
        runs.run(request(), null)

        finish("ok a\n", exitCode = 134)

        assertEquals(
            TestNodeStatus.CRASHED,
            runs.state
                .get()
                .suite("s")
                ?.status
                ?.get(),
        )
    }

    @Test
    fun `a stopped run is stopped though its process exited with 0`() {
        nextProcess = {
            FakeTestProcess {
                close()
                exit(0)
            }
        }
        runs.run(request(), null)

        runs.stop()

        runFxUntil { !runs.running.get() }
        assertEquals(1, processes.single().stops)
        assertEquals(
            TestRunStatus.Stopped,
            runs.state
                .get()
                .status
                .get(),
        )
    }

    @Test
    fun `stop does nothing while nothing runs`() {
        runs.stop()

        runs.run(request(), null)
        finish()
        runs.stop()

        assertEquals(0, processes.single().stops)
    }

    @Test
    fun `a command that cannot start says why and ends its row as failed`() {
        runs.startProcess = { _, _, _ -> throw IOException("Cannot run program \"/bin/zsh\"") }

        runs.run(request(), null)

        assertEquals(
            TestRunStatus.CouldNotStart("Cannot run program \"/bin/zsh\""),
            runs.state
                .get()
                .status
                .get(),
        )
        assertFalse(runs.running.get())
        assertNull(runs.closeWarning())
        assertTrue(taskLog.any { it.contains("failed after") && it.contains("Cannot run program") }, "$taskLog")
        assertTrue(runs.rerunEnabled.get())
    }

    @Test
    fun `no question while nothing is unsaved, and the files under the request's folder are asked for`() {
        val asked = mutableListOf<Path>()
        runs.unsavedUnder = {
            asked.add(it)
            emptyList()
        }

        runs.run(request(), null)

        assertEquals(listOf(folder), asked)
        assertEquals(listOf("open null"), calls)
        assertEquals(1, starts.size)
    }

    @ParameterizedTest
    @CsvSource(
        "SAVE, true, true, true",
        "SAVE, false, true, false",
        "USE_SAVED, true, false, true",
        "CANCEL, true, false, false",
    )
    fun `unsaved files are saved or not as answered, and the run starts unless cancelled or not saved`(
        answer: UnsavedAnswer,
        saveSucceeds: Boolean,
        saved: Boolean,
        started: Boolean,
    ) {
        val files = listOf(folder.resolve("src/lib.rs"), folder.resolve("src/main.rs"))
        val savedFiles = mutableListOf<List<Path>>()
        runs.unsavedUnder = { files }
        runs.askUnsaved = { question, verb, count ->
            calls += "unsaved: $question ($verb, $count files)"
            answer
        }
        runs.save = {
            savedFiles.add(it)
            saveSucceeds
        }

        runs.run(request(), SourceSide.RIGHT)

        assertEquals("unsaved: 2 files in demo have unsaved changes. (Test, 2 files)", calls.first())
        assertEquals(if (saved) listOf(files) else emptyList(), savedFiles)
        assertEquals(if (started) 1 else 0, starts.size)
        assertEquals(started, "open RIGHT" in calls)
    }

    @ParameterizedTest
    @CsvSource(
        "SAVE, true, true, true",
        "SAVE, false, true, false",
        "USE_SAVED, true, false, true",
        "CANCEL, true, false, false",
    )
    fun `asking to save under a folder saves or not as answered, and goes on unless cancelled or not saved`(
        answer: UnsavedAnswer,
        saveSucceeds: Boolean,
        saved: Boolean,
        goesOn: Boolean,
    ) {
        val main = folder.resolve("src/main.rs")
        val savedFiles = mutableListOf<List<Path>>()
        runs.unsavedUnder = { root -> if (root == folder) listOf(main) else emptyList() }
        runs.askUnsaved = { question, verb, count ->
            calls += "unsaved: $question ($verb, $count files)"
            answer
        }
        runs.save = {
            savedFiles.add(it)
            saveSucceeds
        }

        assertEquals(goesOn, runs.askToSaveUnder(folder, "Run"))
        assertEquals(listOf("unsaved: main.rs has unsaved changes. (Run, 1 files)"), calls)
        assertEquals(if (saved) listOf(listOf(main)) else emptyList(), savedFiles)
        assertEquals(0, starts.size, "nothing runs")
    }

    @Test
    fun `asking to save under a folder without unsaved files goes on without a question`() {
        runs.unsavedUnder = { emptyList() }

        assertTrue(runs.askToSaveUnder(folder, "Run"))
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `the unsaved question names one file, or the count and the folder`() {
        assertEquals("main.rs has unsaved changes.", unsavedQuestion(listOf(folder.resolve("src/main.rs")), folder))
        assertEquals(
            "3 files in demo have unsaved changes.",
            unsavedQuestion(listOf(Path.of("a"), Path.of("b"), Path.of("c")), folder),
        )
    }

    @Test
    fun `a run while another runs asks after the unsaved question, and Cancel keeps the running one`() {
        runs.run(request("cargo test a"), null)
        val first = runs.state.get()
        runs.unsavedUnder = { listOf(folder.resolve("src/lib.rs")) }
        runs.askUnsaved = { question, _, _ ->
            calls += "unsaved: $question"
            UnsavedAnswer.USE_SAVED
        }

        runs.run(request("cargo test b"), SourceSide.LEFT)

        assertEquals(
            listOf(
                "open null",
                "unsaved: lib.rs has unsaved changes.",
                "stop: cargo test a is still running. Stop it and run cargo test b?",
            ),
            calls,
        )
        assertEquals(0, processes.single().stops)
        assertSame(first, runs.state.get())
        assertTrue(runs.running.get())
    }

    @Test
    fun `a run cancelled at the unsaved question asks nothing more`() {
        runs.run(request("cargo test a"), null)
        runs.unsavedUnder = { listOf(folder.resolve("src/lib.rs")) }

        runs.run(request("cargo test b"), null)

        assertEquals(listOf("open null", "unsaved: lib.rs has unsaved changes. (Test)"), calls)
    }

    @Test
    fun `stopping the running one for the next starts it, and the stopped one's end leaves it running`() {
        runs.run(request("cargo test a"), null)
        val first = runs.state.get()
        runs.confirmStop = { true }

        runs.run(request("cargo test b"), null)

        assertEquals(1, processes.first().stops)
        assertEquals(listOf("cargo test a --show-output", "cargo test b --show-output"), starts.map { it.commandLine })
        assertNotSame(first, runs.state.get())
        assertEquals("cargo test b", runs.state.get().label)
        runFxUntil { first.status.get() == TestRunStatus.Stopped }
        assertTrue(runs.running.get())
        assertEquals("Tests are still running.", runs.closeWarning())
    }

    @Test
    fun `a run while the last one is being stopped asks nothing and starts, and stays running as that one ends`() {
        runs.run(request("cargo test a"), null)
        val first = runs.state.get()
        runs.stop()

        runs.run(request("cargo test b"), null)

        assertEquals(listOf("open null", "open null"), calls)
        assertEquals(1, processes.first().stops)
        assertEquals("cargo test b", runs.state.get().label)
        runFxUntil { first.status.get() == TestRunStatus.Stopped }
        assertTrue(runs.running.get())
    }

    @Test
    fun `a run after the last one ended asks no stop question`() {
        runs.run(request("cargo test a"), null)
        finish()

        runs.run(request("cargo test b"), null)

        assertEquals(listOf("open null", "open null"), calls)
        assertEquals(2, starts.size)
    }

    @Test
    fun `rerun is enabled once a run started and runs its request again with a new parser`() {
        runs.rerun()
        assertFalse(runs.rerunEnabled.get())
        assertEquals(0, starts.size)

        runs.run(request(), SourceSide.LEFT)
        assertTrue(runs.rerunEnabled.get())
        finish()

        runs.rerun()

        assertEquals(listOf("cargo test a --show-output", "cargo test a --show-output"), starts.map { it.commandLine })
        assertEquals(2, parsers)
        assertEquals(listOf("open LEFT", "open null"), calls)
    }

    @Test
    fun `rerun failed runs the failed tests through the request, and rerun then repeats that`() {
        val asked = mutableListOf<List<TestId>>()
        val failedRequest = request("cargo test b --exact")
        runs.run(
            request {
                asked += it
                failedRequest
            },
            null,
        )
        assertFalse(runs.rerunFailedEnabled.get())
        finish("fail b\nok a\nfail c\n", exitCode = 101)
        assertTrue(runs.rerunFailedEnabled.get())

        runs.rerunFailed()
        finish()
        runs.rerun()

        assertEquals(listOf(listOf(TestId("s", "b"), TestId("s", "c"))), asked)
        assertEquals(
            listOf(
                "cargo test a --show-output",
                "cargo test b --exact --show-output",
                "cargo test b --exact --show-output",
            ),
            starts.map { it.commandLine },
        )
        assertFalse(runs.rerunFailedEnabled.get())
    }

    @Test
    fun `rerun failed is disabled and does nothing without failed tests`() {
        runs.rerunFailed()
        runs.run(request { fail("not to be asked") }, null)
        finish("ok a\n")

        runs.rerunFailed()

        assertFalse(runs.rerunFailedEnabled.get())
        assertEquals(1, starts.size)
    }

    @Test
    fun `rerun failed is disabled and does nothing when the request cannot rerun failed tests`() {
        runs.run(request(rerunFailed = null), null)
        finish("fail b\n", exitCode = 101)

        runs.rerunFailed()

        assertFalse(runs.rerunFailedEnabled.get())
        assertEquals(1, starts.size)
    }

    @Test
    fun `a running run shows a background task row whose cancel stops it, and the row ends with the run`() {
        runs.run(request(), null)
        assertEquals(1, tasks.shown.size)
        val row = tasks.shown.single()

        row.cancel()

        assertEquals("Tests: cargo test a", row.name.get())
        assertEquals(1, processes.single().stops)
        runFxUntil { !runs.running.get() }
        assertEquals(emptyList(), tasks.shown)
    }

    @Test
    fun `a run that ended removes its row`() {
        runs.run(request(), null)

        finish()

        assertEquals(emptyList(), tasks.shown)
        assertTrue(taskLog.any { it.contains("finished in") }, "$taskLog")
    }

    @Test
    fun `clear forgets the results and the last request but leaves a running run`() {
        runs.run(request { request() }, null)
        processes.single().print("fail b\n")
        runFxUntil { runs.rerunFailedEnabled.get() }
        val shown = runs.state.get()

        runs.clear()
        finish("ok late\n", exitCode = 101)

        val cleared = runs.state.get()
        assertNotSame(shown, cleared)
        assertEquals(TestRunStatus.Idle, cleared.status.get())
        assertEquals(emptyList(), cleared.log)
        assertEquals(listOf("fail b", "ok late"), shown.log)
        assertEquals(0, processes.single().stops)
        assertFalse(runs.rerunEnabled.get())
        assertFalse(runs.rerunFailedEnabled.get())
        runs.rerun()
        assertEquals(1, starts.size)
    }

    @Test
    fun `a notice opens the tab from its side with its text and actions, and the next notice replaces it`() {
        val review = TestRunAction("Review…") { calls += "review" }

        runs.showNotice("Cargo is off until the folder is trusted.", listOf(review), SourceSide.RIGHT)

        assertEquals(listOf("open RIGHT"), calls)
        val shown = runs.notice.get()
        assertEquals("Cargo is off until the folder is trusted.", shown?.text)
        assertEquals(listOf(review), shown?.actions)

        runs.showNotice("No cargo found.", emptyList(), null)

        assertEquals("No cargo found.", runs.notice.get()?.text)
        assertEquals(listOf("open RIGHT", "open null"), calls)
    }

    @Test
    fun `a run that starts removes the notice, one cancelled keeps it, and a running run goes on under a notice`() {
        runs.showNotice("No cargo found.", emptyList(), null)
        runs.unsavedUnder = { listOf(folder.resolve("src/lib.rs")) }
        runs.run(request(), null)
        assertEquals("No cargo found.", runs.notice.get()?.text)

        runs.unsavedUnder = { emptyList() }
        runs.run(request(), null)
        assertNull(runs.notice.get())

        runs.showNotice("Cargo is off until the folder is trusted.", emptyList(), null)
        assertEquals(0, processes.single().stops)
        assertTrue(runs.running.get())
    }

    @Test
    fun `a notice's remover takes that notice and leaves the results and Rerun`() {
        runs.run(request(), null)
        runs.showNotice("No cargo found.", emptyList(), null)
        val remove = runs.noticeRemover()
        val results = runs.state.get()

        remove()

        assertNull(runs.notice.get())
        assertSame(results, runs.state.get())
        assertTrue(runs.rerunEnabled.get())
    }

    @Test
    fun `a notice's remover leaves a newer notice, even one of the same text`() {
        runs.showNotice("No cargo found.", emptyList(), null)
        val remove = runs.noticeRemover()
        runs.showNotice("No cargo found.", emptyList(), null)
        val newer = runs.notice.get()

        remove()

        assertSame(newer, runs.notice.get())
    }

    @Test
    fun `clear removes the notice`() {
        runs.showNotice("No cargo found.", emptyList(), null)

        runs.clear()

        assertNull(runs.notice.get())
    }

    @Test
    fun `closing the window stops the running run, and later runs do nothing`() {
        runs.run(request(), null)

        runs.close()
        runs.run(request(), null)

        assertEquals(1, processes.single().stops)
        assertEquals(1, starts.size)
        assertEquals(listOf("open null"), calls)
    }

    @Test
    fun `closing the window without a run does nothing`() {
        assertNull(runCatching { runs.close() }.exceptionOrNull())
    }

    @Test
    fun `there is no close warning before and after a run`() {
        assertNull(runs.closeWarning())
        runs.run(request(), null)
        assertEquals("Tests are still running.", runs.closeWarning())

        finish()

        assertNull(runs.closeWarning())
    }

    @Test
    fun `the stop question names both runs`() {
        assertEquals(
            "cargo test a is still running. Stop it and run cargo test b?",
            stopQuestion("cargo test a", "cargo test b"),
        )
    }

    @Test
    fun `a start that fails otherwise ends the run as well, and a stop after it does nothing`() {
        // As when pty4j's native library cannot load.
        runs.startProcess = { _, _, _ -> throw IllegalStateException("no native library") }

        val thrown = runCatching { runs.run(request(), null) }.exceptionOrNull()
        runs.stop()

        assertNull(thrown)
        assertEquals(
            TestRunStatus.CouldNotStart("no native library"),
            runs.state
                .get()
                .status
                .get(),
        )
        assertFalse(runs.running.get())
        assertNull(runs.closeWarning())
    }

    @Test
    fun `a command that cannot start without a reason names the error`() {
        runs.startProcess = { _, _, _ -> throw IOException() }

        runs.run(request(), null)

        assertEquals(
            TestRunStatus.CouldNotStart("java.io.IOException"),
            runs.state
                .get()
                .status
                .get(),
        )
    }

    @Test
    fun `the unsaved question names a root without a name by its path`() {
        assertEquals(
            "2 files in / have unsaved changes.",
            unsavedQuestion(listOf(Path.of("/a"), Path.of("/b")), Path.of("/")),
        )
    }

    @Test
    fun `an unset save saves nothing, so Save and Test runs nothing`() {
        runs.unsavedUnder = { listOf(folder.resolve("src/lib.rs")) }
        runs.askUnsaved = { _, _, _ -> UnsavedAnswer.SAVE }

        runs.run(request(), null)

        assertEquals(0, starts.size)
    }

    @Test
    fun `the window's runs start with Thoreau's own environment`() {
        val windowRuns =
            TestRuns(tasks).apply {
                // The output's steps are dropped: this test looks only at the start.
                dispatch = {}
                startProcess = { commandLine, folder, environment ->
                    starts += Start(commandLine, folder, environment)
                    FakeTestProcess()
                }
            }

        windowRuns.run(request(), null)

        assertEquals(System.getenv() + mapOf("CARGO_TERM_COLOR" to "never"), starts.single().environment)
        windowRuns.stop()
    }

    @Test
    fun `a run's output is read on a platform thread that ends with its task`() {
        // pty4j reads in a native call, which would pin a virtual thread's carrier for the whole run.
        val thread = CompletableFuture<Thread>()

        TestRuns(tasks, emptyMap()).startThread("Test run output", Runnable { thread.complete(Thread.currentThread()) })

        val reader = thread.get(20, TimeUnit.SECONDS)
        assertFalse(reader.isVirtual)
        assertEquals("Test run output", reader.name)
        reader.join(20_000)
        assertFalse(reader.isAlive)
    }

    @Test
    fun `a real command runs through the login shell and its output reaches the state`(
        @TempDir home: Path,
    ) {
        // /bin/sh as the login shell, as on Linux and macOS, with a home of its own: no startup file of the user's runs.
        val realRuns = TestRuns(tasks, System.getenv()).apply { dispatch = { fx.put(it) } }
        val real =
            TestRunRequest(
                label = "echo",
                folder = home,
                commandLine = "echo hello; echo \"in \$(pwd)\"",
                environment = mapOf("SHELL" to "/bin/sh", "HOME" to home.toString()),
                unsavedRoot = home,
                parser = { FakeParser() },
                rerunFailed = null,
                navigate = null,
                resolveLink = { null },
            )

        realRuns.run(real, null)
        runFxUntil { !realRuns.running.get() }

        val state = realRuns.state.get()
        assertEquals(TestRunStatus.Passed, state.status.get())
        assertTrue("hello" in state.log, "${state.log}")
        assertEquals(
            home.toRealPath(),
            Path.of(state.log.single { it.startsWith("in ") }.removePrefix("in ")).toRealPath(),
        )
        assertTrue(checkNotNull(state.total.get()) > Duration.ZERO)
    }
}
