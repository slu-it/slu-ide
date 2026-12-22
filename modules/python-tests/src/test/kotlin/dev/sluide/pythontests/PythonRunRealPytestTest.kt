package dev.sluide.pythontests

import dev.sluide.pythontests.run.RunnerScript
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestNode
import dev.sluide.testruns.TestNodeStatus
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testruns.TestRunState
import dev.sluide.testruns.TestRunStatus
import dev.sluide.testruns.TestRuns
import dev.sluide.testruns.testRunsWithoutToolkit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val SOURCE = """import pytest


def answer():
    return 41


def test_passes():
    pass


def test_fails():
    assert answer() == 42


@pytest.mark.parametrize("n", [1, 2])
def test_case(n):
    assert n == 1
"""

/** A run of the whole path waits this long for python. */
private const val DEADLINE_SECONDS = 120L

/**
 * From a launch to the results tree and back to the sources, all real: `PythonTests` as the window wires it, `TestRuns`
 * with the login shell, runner.py, the report file and the parser. The python in `SLUIDE_TEST_PYTEST` (one that has
 * pytest); skipped without it.
 */
internal class PythonRunRealPytestTest {
    @TempDir
    lateinit var temp: Path

    /** The steps for the JavaFX thread; the test's thread runs them. */
    private val fx = LinkedBlockingQueue<Runnable>()

    private var testRuns: TestRuns? = null

    @AfterEach
    fun close() {
        testRuns?.close()
    }

    /** A project whose `.venv` leads to [python]. */
    private fun project(python: String): Path {
        val project = Files.createDirectories(temp.toRealPath().resolve("project"))
        Files.writeString(project.resolve("pyproject.toml"), "[project]\nname = \"scratch\"\nversion = \"1\"\n")
        Files.createDirectories(project.resolve("tests"))
        Files.writeString(project.resolve("tests/test_a.py"), SOURCE)
        val bin = Files.createDirectories(project.resolve(".venv/bin"))
        Files.writeString(project.resolve(".venv/pyvenv.cfg"), "")
        // The site-packages by which pytest is found.
        val lib = Path.of(python).parent.resolveSibling("lib")
        Files.createSymbolicLink(project.resolve(".venv/lib"), lib)
        // A script and not a link: python would take a link's folder for its virtual environment.
        val wrapper = Files.writeString(bin.resolve("python"), "#!/bin/sh\nexec '$python' \"\$@\"\n")
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwxr-xr-x"))
        return project
    }

    private fun pumpUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS)
        while (!condition()) {
            assertTrue(System.nanoTime() < deadline, "not done in $DEADLINE_SECONDS s: ${testRuns?.state?.get()?.log}")
            fx.poll(20, TimeUnit.MILLISECONDS)?.run()
        }
    }

    private fun run(request: TestRunRequest): TestRunState {
        val runs = testRuns!!
        runs.run(request, null)
        val state = runs.state.get()
        pumpUntil { state.status.get() != TestRunStatus.Running }
        return state
    }

    private fun leaves(node: TestNode): List<TestNode> =
        if (node.id != null) listOf(node) else node.children.flatMap(::leaves)

    private fun results(state: TestRunState) =
        state.suites.flatMap(::leaves).associate { it.id!!.name to it.status.get() }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a run shows its tests, reruns a failed case and leads back to the sources`(linked: Boolean) {
        val python = System.getenv("SLUIDE_TEST_PYTEST")
        assumeTrue(python != null, "no SLUIDE_TEST_PYTEST")
        val real = project(python!!)
        val window = if (linked) Files.createSymbolicLink(temp.toRealPath().resolve("link"), real) else real
        val home = Files.createDirectories(temp.resolve("home"))
        val environment =
            System.getenv() +
                mapOf("SHELL" to "/bin/sh", "HOME" to "$home", "PYTEST_DEBUG_TEMPROOT" to "$temp")
        val runs = testRunsWithoutToolkit(environment, temp) { fx.put(it) }
        testRuns = runs
        val opened = mutableListOf<Pair<Path, Int>>()
        runs.openFile = { file, line -> opened += file to line }
        val tests =
            PythonTests(runs, RunnerScript(temp.resolve("cache"))).apply {
                projectFolder = { window }
                lookups = Executor { it.run() }
                dispatch = { fx.put(it) }
            }
        val source = window.resolve("tests/test_a.py")
        val launches = mutableListOf<PythonLaunch>()

        tests.launchFor(source) { launches += it }
        pumpUntil { launches.isNotEmpty() }
        val request = (launches.single() as PythonLaunch.Tests).request

        assertEquals(window, request.folder)
        assertEquals(window, request.unsavedRoot)
        assertEquals(
            "${window.resolve(".venv/bin/python")} ${RunnerScript(temp.resolve("cache")).file()} tests/test_a.py",
            request.commandLine,
        )
        val state = run(request)
        val log = state.log.joinToString("\n")

        assertEquals(TestRunStatus.Failed(1), state.status.get(), log)
        assertEquals(listOf("tests/test_a.py"), state.suites.map { it.label })
        assertEquals(
            mapOf(
                "test_passes" to TestNodeStatus.PASSED,
                "test_fails" to TestNodeStatus.FAILED,
                "test_case[1]" to TestNodeStatus.PASSED,
                "test_case[2]" to TestNodeStatus.FAILED,
            ),
            results(state),
            log,
        )
        // The cases stand under their test.
        assertEquals(
            listOf("[1]", "[2]"),
            state.suites
                .single()
                .children
                .single { it.label == "test_case" }
                .children
                .map { it.label },
        )
        val leaves = state.suites.flatMap(::leaves)
        for (test in leaves) assertNotNull(test.duration.get(), "${test.label} has a duration")

        // A link of the failure's output.
        val failure =
            leaves
                .single { it.id!!.name == "test_fails" }
                .output
                .get()
        val link = assertNotNull(Regex("""(\S+\.py):(\d+)""").find(failure), failure)
        assertEquals(source, request.resolveLink(link.groupValues[1]), failure)
        assertEquals("13", link.groupValues[2], failure)
        // And one as an absolute path, which pytest prints as a real one.
        assertEquals(source, request.resolveLink(real.resolve("tests/test_a.py").toString()))

        request.navigate!!(TestId("tests/test_a.py", "test_case[2]"))
        pumpUntil { opened.isNotEmpty() }
        assertEquals(listOf(source to 17), opened)

        // Rerun Failed of the Tests tab: the engine names the failed tests of the run itself.
        runs.rerunFailed()
        val failed = runs.state.get()
        pumpUntil { failed.status.get() != TestRunStatus.Running }
        assertEquals(
            mapOf("test_fails" to TestNodeStatus.FAILED, "test_case[2]" to TestNodeStatus.FAILED),
            results(failed),
            failed.log.joinToString("\n"),
        )

        val rerun = request.rerunFailed!!(listOf(TestId("tests/test_a.py", "test_case[2]")))
        assertEquals(window, rerun.folder)
        val again = run(rerun)
        assertEquals(
            mapOf("test_case[2]" to TestNodeStatus.FAILED),
            results(again),
            again.log.joinToString("\n"),
        )
    }
}
