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
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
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

/** A member whose config would collect another test than the root's does. */
private val CHECKS =
    mapOf(
        "member/pytest.ini" to "[pytest]\npython_functions = check_*\n",
        "member/tests/test_a.py" to "def test_y():\n    assert False\n\n\ndef check_y():\n    pass\n",
    )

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

    /** A project of [files] whose `.venv` leads to [python]. */
    private fun project(
        python: String,
        files: Map<String, String>,
    ): Path {
        val project = Files.createDirectories(temp.toRealPath().resolve("project"))
        for ((name, text) in files) {
            Files.createDirectories(project.resolve(name).parent)
            Files.writeString(project.resolve(name), text)
        }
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

    /** The test runs and Python tests of a window on [folder]. */
    private fun window(folder: Path): Pair<TestRuns, PythonTests> {
        val home = Files.createDirectories(temp.resolve("home"))
        val environment =
            System.getenv() +
                mapOf("SHELL" to "/bin/sh", "HOME" to "$home", "PYTEST_DEBUG_TEMPROOT" to "$temp")
        val runs = testRunsWithoutToolkit(environment, temp) { fx.put(it) }
        testRuns = runs
        val tests =
            PythonTests(runs, RunnerScript(temp.resolve("cache"))).apply {
                projectFolder = { folder }
                lookups = Executor { it.run() }
                dispatch = { fx.put(it) }
            }
        return runs to tests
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
        val real =
            project(
                python!!,
                mapOf(
                    "pyproject.toml" to "[project]\nname = \"scratch\"\nversion = \"1\"\n",
                    "tests/test_a.py" to SOURCE,
                ),
            )
        val window = if (linked) Files.createSymbolicLink(temp.toRealPath().resolve("link"), real) else real
        val (runs, tests) = window(window)
        val opened = mutableListOf<Pair<Path, Int>>()
        runs.openFile = { file, line -> opened += file to line }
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

    /**
     * A run of the root and the rerun of its failed test, which lies in a member folder: pytest would pick the member's
     * config for the rerun alone. [options] is what the rerun passes, `ROOT` for the project's folder.
     */
    @ParameterizedTest
    @EnumSource(Members::class)
    fun `a rerun runs under the first run's config, not a member's`(members: Members) {
        val python = System.getenv("SLUIDE_TEST_PYTEST")
        assumeTrue(python != null, "no SLUIDE_TEST_PYTEST")
        val project = project(python!!, members.files)
        // Above the project: pytest leaves it alone, or (7.0 without a config) loads it in both runs.
        val loaded = temp.toRealPath().resolve("loaded")
        Files.writeString(temp.toRealPath().resolve("conftest.py"), "open(r'$loaded', 'w').close()\n")
        val (_, tests) = window(project)
        val launches = mutableListOf<PythonLaunch>()

        tests.launchFor(project) { launches += it }
        pumpUntil { launches.isNotEmpty() }
        val request = (launches.single() as PythonLaunch.Tests).request
        val failed = mapOf("test_y" to TestNodeStatus.FAILED)
        val first = run(request)
        assertEquals(failed, results(first).filterValues { it == TestNodeStatus.FAILED }, first.log.joinToString("\n"))
        val outer = Files.deleteIfExists(loaded)

        val rerun = request.rerunFailed!!(listOf(TestId("member/tests/test_a.py", "test_y")))
        val again = run(rerun)

        assertEquals(failed, results(again), again.log.joinToString("\n"))
        assertEquals(outer, Files.exists(loaded), "the outer conftest.py")
        val runner = RunnerScript(temp.resolve("cache")).file()
        val options = rerun.commandLine.substringAfter("$runner ").substringBefore("member/")
        // pytest 7.0 has no confcutdir without a config file.
        val expected = members.options.replace("ROOT", "$project")
        assertEquals(expected, options.replace(" --confcutdir=$project", ""))
    }

    /**
     * Without any config a member's `setup.py` would move the rerun's rootdir there, and pytest would no longer load
     * the root's `conftest.py`.
     */
    @Test
    fun `a rerun after a fix still has the root's fixtures, beside a member's setup py`() {
        val python = System.getenv("SLUIDE_TEST_PYTEST")
        assumeTrue(python != null, "no SLUIDE_TEST_PYTEST")
        val source = "def test_y(f):\n    assert f == %d\n"
        val project =
            project(
                python!!,
                mapOf(
                    "conftest.py" to "import pytest\n\n\n@pytest.fixture\ndef f():\n    return 1\n",
                    "member/setup.py" to "",
                    "member/tests/test_a.py" to source.format(2),
                ),
            )
        val (_, tests) = window(project)
        val launches = mutableListOf<PythonLaunch>()
        tests.launchFor(project) { launches += it }
        pumpUntil { launches.isNotEmpty() }
        val request = (launches.single() as PythonLaunch.Tests).request
        assertEquals(mapOf("test_y" to TestNodeStatus.FAILED), results(run(request)))
        // Another size, or python takes the bytecode it cached within the same second.
        Files.writeString(project.resolve("member/tests/test_a.py"), source.format(1) + "# fixed\n")

        val again = run(request.rerunFailed!!(listOf(TestId("member/tests/test_a.py", "test_y"))))

        assertEquals(mapOf("test_y" to TestNodeStatus.PASSED), results(again), again.log.joinToString("\n"))
    }
}

/** A root and a member folder with a config of its own; [options] the rerun's, before its test. */
internal enum class Members(
    val files: Map<String, String>,
    val options: String,
) {
    PYTHONPATH(
        mapOf(
            "pyproject.toml" to "[tool.pytest.ini_options]\npythonpath = [\"src\"]\n",
            "src/lib.py" to "x = 1\n",
            "member/pytest.ini" to "[pytest]\n",
            "member/tests/test_a.py" to "from lib import x\n\n\ndef test_y():\n    assert x == 2\n",
        ),
        "--rerun -cROOT/pyproject.toml --rootdir=ROOT ",
    ),
    OTHER_NAMES(
        mapOf("pyproject.toml" to "[tool.pytest.ini_options]\n") + CHECKS,
        "--rerun -cROOT/pyproject.toml --rootdir=ROOT ",
    ),
    NO_CONFIG_AT_THE_ROOT(CHECKS, "--rerun -c/dev/null --rootdir=ROOT "),

    // Nothing in the way: the command of before.
    NO_CONFIG_AT_ALL(mapOf("member/tests/test_a.py" to "def test_y():\n    assert False\n"), "--rerun "),
}
