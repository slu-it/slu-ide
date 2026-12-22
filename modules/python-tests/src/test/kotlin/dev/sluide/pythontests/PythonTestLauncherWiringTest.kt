package dev.sluide.pythontests

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testruns.TestRuns
import dev.sluide.testruns.UnsavedAnswer
import dev.sluide.testruns.noticeActions
import dev.sluide.testruns.noticeText
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals

/** The launcher of a window: the real [PythonTests] and [TestRuns], which tell what reached them. */
internal class PythonTestLauncherWiringTest {
    @TempDir
    lateinit var tmp: Path

    private val window: Path get() = tmp.toRealPath()

    private val calls = mutableListOf<String>()

    private val tests =
        PythonTests({ Path.of("/cache/runner.py") }, { _, _, _ -> error("unused") }, { _, _ -> }).apply {
            projectFolder = { window }
            lookups = Executor { it.run() }
            dispatch = { it.run() }
        }

    private val testRuns =
        TestRuns(BackgroundTasks()).apply {
            unsavedUnder = { listOf(it.resolve("a.py")) }
            openTab = { calls += "tab $it" }
        }

    private fun answerUnsaved(answer: UnsavedAnswer) {
        testRuns.askUnsaved = { _, verb, _ ->
            calls += "unsaved, $verb"
            answer
        }
    }

    private fun terminals() {
        tests.runInTerminal = { folder, name, command -> calls += "terminal $folder '$name' $command" }
    }

    private fun script(): Path = Files.writeString(window.resolve("main.py"), "")

    private val main = PythonRunnable(PythonRunKind.MAIN, emptyList(), 0, 0..0)

    @ParameterizedTest
    @EnumSource(value = UnsavedAnswer::class, names = ["USE_SAVED", "CANCEL"])
    fun `a script asks the window's test runs, then runs in the window's terminal`(answer: UnsavedAnswer) {
        answerUnsaved(answer)
        terminals()
        val file = script()

        PythonTestLauncher(tests, testRuns).launch(file, main, null)

        val terminal = "terminal $window 'Run main.py' python3 main.py"
        assertEquals(listOfNotNull("unsaved, Run", terminal.takeIf { answer == UnsavedAnswer.USE_SAVED }), calls)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a notice's Use python3 removes that notice of the window's test runs, not a newer one`(newer: Boolean) {
        Files.writeString(window.resolve("pyproject.toml"), "")
        terminals()
        PythonTestLauncher(tests, testRuns).launch(script(), main, null)
        assertEquals("No virtual environment for ${window.fileName}.", testRuns.noticeText())
        val usePython3 = testRuns.noticeActions().single { it.label == "Use python3" }
        answerUnsaved(UnsavedAnswer.USE_SAVED)
        if (newer) testRuns.showNotice("Another.", emptyList(), null)

        usePython3.perform()

        assertEquals("terminal $window 'Run main.py' python3 main.py", calls.last())
        assertEquals("Another.".takeIf { newer }, testRuns.noticeText())
    }

    @Test
    fun `a test run is given to the window's test runs`() {
        answerUnsaved(UnsavedAnswer.CANCEL)

        PythonTestLauncher(tests, testRuns).launch(window.resolve("test_a.py"), null)

        assertEquals(listOf("unsaved, Test"), calls)
    }

    @Test
    fun `a problem is a notice of the window's test runs, on the other side`() {
        Files.writeString(window.resolve("pyproject.toml"), "")

        PythonTestLauncher(tests, testRuns).launch(window, SourceSide.LEFT)

        assertEquals(listOf("tab LEFT"), calls)
    }

    @Test
    fun `the links of a notice reach the window's terminal and remember python3`() {
        Files.writeString(window.resolve("pyproject.toml"), "")
        val launches = WindowLaunches(tests)
        // Before the window has set its terminals nothing happens.
        launches.runInTerminal(window, "a", "b")
        terminals()

        launches.runInTerminal(window, "uv sync (p)", "uv sync")
        launches.usePython3(window)
        val results = mutableListOf<PythonLaunch>()
        launches.launchFor(script(), main) { results += it }

        assertEquals(listOf("terminal $window 'uv sync (p)' uv sync"), calls)
        assertEquals(listOf<PythonLaunch>(PythonLaunch.Terminal(window, "Run main.py", "python3 main.py")), results)
    }

    @Test
    fun `the targets hand a request to the window's test runs`() {
        answerUnsaved(UnsavedAnswer.CANCEL)
        val request =
            TestRunRequest("pytest", window, "pytest", emptyMap(), window, { error("unused") }, null, null, { null })

        WindowTargets(testRuns).run(request, SourceSide.RIGHT)

        assertEquals(listOf("unsaved, Test"), calls)
    }
}
