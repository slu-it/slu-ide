package dev.sluide.pythontests

import dev.sluide.pythontests.run.REPORT_VARIABLE
import dev.sluide.pythontests.run.ReportedTest
import dev.sluide.pythontests.run.ReportedTests
import dev.sluide.testruns.TestEvent
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestOutputParser
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

internal class PythonTestsTest {
    @TempDir
    lateinit var tmp: Path

    private val window: Path get() = tmp.toRealPath().resolve("w")

    private var open: Path? = null
    private val queue = mutableListOf<Runnable>()
    private var lookups = Executor { it.run() }
    private val opened = mutableListOf<Pair<Path, Int>>()
    private var runnerFails = false
    private var runnerWrites = 0
    private var runnerThrows: RuntimeException? = null

    /** What each parser was made with. */
    private val parsers = mutableListOf<Triple<Path, String, ReportedTests>>()

    private val parser =
        object : TestOutputParser {
            override fun line(line: String) = emptyList<TestEvent>()

            override fun ended(exitCode: Int) = emptyList<TestEvent>()
        }

    private val runner = Path.of("/cache/runner.py")

    private val tests: PythonTests by lazy {
        PythonTests(
            {
                runnerWrites++
                runnerThrows?.let { throw it }
                if (runnerFails) throw AccessDeniedException("/cache/pytest-runner") else runner
            },
            { folder, python, reported ->
                parsers += Triple(folder, python, reported)
                parser
            },
            { file, line -> opened += file to line },
        ).apply {
            open = window
            projectFolder = { this@PythonTestsTest.open }
            lookups = Executor { this@PythonTestsTest.lookups.execute(it) }
            dispatch = { queue += it }
        }
    }

    private fun pump() {
        while (queue.isNotEmpty()) queue.removeFirst().run()
    }

    private fun write(
        relative: String,
        text: String = "",
    ): Path {
        val file = window.resolve(relative)
        Files.createDirectories(file.parent)
        return Files.writeString(file, text)
    }

    private fun venv(
        relative: String = ".venv",
        pytest: Boolean = true,
        pip: Boolean = false,
    ) {
        write("$relative/pyvenv.cfg")
        val python = write("$relative/bin/python")
        Files.setPosixFilePermissions(python, PosixFilePermissions.fromString("rwxr-xr-x"))
        val site = "$relative/lib/python3.13/site-packages"
        Files.createDirectories(window.resolve(site))
        if (pytest) Files.createDirectories(window.resolve("$site/pytest"))
        if (pip) Files.createDirectories(window.resolve("$site/pip"))
    }

    private fun launch(path: Path): PythonLaunch {
        val results = mutableListOf<PythonLaunch>()
        tests.launchFor(path) { results += it }
        assertEquals(emptyList(), results, "done comes on the FX thread only")
        pump()
        assertEquals(1, results.size, "done is called once")
        return results.single()
    }

    private fun launch(
        file: Path,
        runnable: PythonRunnable,
    ): PythonLaunch {
        val results = mutableListOf<PythonLaunch>()
        tests.launchFor(file, runnable) { results += it }
        pump()
        assertEquals(1, results.size, "done is called once")
        return results.single()
    }

    private fun testsLaunch(path: Path): TestRunRequest = assertIs<PythonLaunch.Tests>(launch(path)).request

    private fun problem(path: Path) = assertIs<PythonLaunch.Problem>(launch(path))

    private fun runnable(
        kind: PythonRunKind,
        vararg names: String,
    ) = PythonRunnable(kind, names.toList(), 0, 0..1)

    // appliesTo, runsScript

    /** [applies] and [runs] are what Run Tests and the Run of a script offer for [path]. */
    @ParameterizedTest
    @CsvSource(
        "p/test_a.py,          true,  true",
        "p/main.py,            false, true",
        "p/win.pyw,            false, true",
        "p/stub.pyi,           false, false",
        "p/notes.txt,          false, false",
        "p/gone_test.py,       false, false",
        "p,                    true,  false",
        "p/tests,              true,  false",
        "p/uv,                 true,  false",
        "loose/test_a.py,      true,  true",
        "loose,                false, false",
        "'',                   false, false",
        "p/.smoke_test.py,     true,  true",
        "q,                    false, false",
        "q/test_q.py,          true,  true",
        "p/.venv/test_v.py,    false, false",
        "p/.venv,              false, false",
        "p/.hidden/test_h.py,  false, true",
        "p/.hidden,            false, false",
        "p/.hidden/deep,       false, false",
        "p/node_modules,       false, false",
        "p/node_modules/test_n.py, false, true",
        "p/__pycache__/test_c.py,  false, true",
        "p/lib/site-packages/test_s.py, false, false",
        "p/lib/site-packages,  false, false",
        "../outside/test_o.py, false, false",
        "../outside,           false, false",
    )
    fun `what is offered`(
        path: String,
        applies: Boolean,
        runs: Boolean,
    ) {
        for (file in listOf(
            "p/pyproject.toml",
            "q/myenv/pyvenv.cfg",
            "q/test_q.py",
            "p/test_a.py",
            "p/main.py",
            "p/win.pyw",
            "p/stub.pyi",
            "p/notes.txt",
            "p/tests/x",
            "p/uv/uv.lock",
            "loose/test_a.py",
            "p/.hidden/test_h.py",
            "p/.smoke_test.py",
            "p/.hidden/deep/x",
            "p/node_modules/test_n.py",
            "p/__pycache__/test_c.py",
            "p/lib/site-packages/test_s.py",
            "p/.venv/test_v.py",
            "../outside/test_o.py",
            "../outside/pyproject.toml",
        )) {
            write(file)
        }
        venv("p/.venv")
        tests

        val given = window.resolve(path)

        assertEquals(applies, tests.appliesTo(given), "appliesTo")
        assertEquals(runs, tests.runsScript(given), "runsScript")
    }

    /** An offer is made on the FX thread: it may look for names, never list a folder. */
    @ParameterizedTest
    @CsvSource(
        "a/.venv/pyvenv.cfg, true",
        "a/venv/pyvenv.cfg,  true",
        "a/env/pyvenv.cfg,   true",
        "a/uv.lock,          true",
        "a/pyproject.toml,   true",
        "a/setup.py,         false",
    )
    fun `a folder is offered by its markers, without being listed`(
        marker: String,
        applies: Boolean,
    ) {
        write(marker)
        write("a/t/x")
        val folder = window.resolve("a")
        tests
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("--x------"))
        try {
            // Root lists it all the same.
            assumeFalse(Files.isReadable(folder))

            assertEquals(applies, tests.appliesTo(folder))
            assertEquals(applies, tests.appliesTo(folder.resolve("t")))
        } finally {
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"))
        }
    }

    @Test
    fun `a marker above the project folder makes no project of it`() {
        val folder = Files.createDirectories(window.resolve("a"))
        Files.writeString(window.resolveSibling("pyproject.toml"), "")

        assertFalse(tests.appliesTo(folder))
    }

    @Test
    fun `the python_files of the project decide which files are tests`() {
        write("pytest.ini", "[pytest]\npython_files = check_*.py\n")
        val check = write("check_a.py")
        val test = write("test_a.py")
        tests

        assertTrue(tests.appliesTo(check))
        assertFalse(tests.appliesTo(test))
    }

    @Test
    fun `without a project folder nothing is offered and a launch says so`() {
        val file = write("test_a.py")
        tests
        open = null

        assertFalse(tests.appliesTo(file))
        assertFalse(tests.runsScript(file))
        val expected = PythonLaunch.Problem("No project folder is open.", emptyList())
        assertEquals(expected, launch(file))
        assertEquals(expected, launch(file, runnable(PythonRunKind.TEST, "test_a")))
    }

    @Test
    fun `a project closed between the click and the answer is not run`() {
        val file = write("test_a.py")
        val queued = mutableListOf<Runnable>()
        lookups = Executor { queued += it }
        val results = mutableListOf<PythonLaunch>()
        tests.launchFor(file) { results += it }

        queued.single().run()
        open = null
        pump()

        assertEquals(listOf<PythonLaunch>(PythonLaunch.Problem("No project folder is open.", emptyList())), results)
    }

    // launches

    @Test
    fun `lookups wait for their executor`() {
        val file = write("test_a.py")
        val queued = mutableListOf<Runnable>()
        lookups = Executor { queued += it }

        tests.launchFor(file) {}
        tests.launchFor(file, runnable(PythonRunKind.MAIN)) {}

        assertEquals(2, queued.size)
        assertEquals(0, queue.size)
    }

    @Test
    fun `a uv workspace member runs in its own folder with the workspace's venv`() {
        write("uv.lock")
        venv()
        write("m/pyproject.toml")
        val file = write("m/tests/test_a.py")

        val log = LogCapture(PythonTests::class.java.name)

        val request = log.use { testsLaunch(file) }

        assertEquals(emptyList(), log.messages(), "a lookup that works logs nothing")
        assertEquals(window.resolve("m"), request.folder)
        assertEquals("${window.resolve(".venv/bin/python")} /cache/runner.py tests/test_a.py", request.commandLine)
        assertEquals("pytest tests/test_a.py", request.label)
        assertEquals(REPORT_VARIABLE, request.reportVariable)
        request.parser()
        assertEquals(window.resolve("m") to ".venv", parsers.single().let { it.first to it.second })
    }

    @Test
    fun `a test or class runs by its node id, with all its cases`() {
        venv()
        val file = write("test_a.py")

        for (kind in listOf(PythonRunKind.TEST, PythonRunKind.CLASS)) {
            val launch = assertIs<PythonLaunch.Tests>(launch(file, runnable(kind, "TestA", "test_x")))

            assertEquals("pytest test_a.py::TestA::test_x", launch.request.label)
        }
    }

    @Test
    fun `a main block runs the script in a terminal named after its path in the window`() {
        write("m/pyproject.toml")
        venv("m/.venv", pytest = false)
        val file = write("m/src/main.py")

        val launch = launch(file, runnable(PythonRunKind.MAIN))

        assertEquals(0, runnerWrites, "a script needs no runner")
        assertEquals(
            PythonLaunch.Terminal(
                window.resolve("m"),
                "Run m/src/main.py",
                "${window.resolve("m/.venv/bin/python")} src/main.py",
            ),
            launch,
        )
    }

    @Test
    fun `without a project python3 runs in the window folder, without a check for pytest`() {
        val file = write("a b/test_a.py")

        val request = testsLaunch(file)

        assertEquals(window, request.folder)
        assertEquals("python3 /cache/runner.py 'a b/test_a.py'", request.commandLine)
        request.parser()
        assertEquals("python3", parsers.single().second)
    }

    @Test
    fun `two projects in one window run each with its own python`() {
        write("a/pyproject.toml")
        venv("a/.venv")
        write("b/pyproject.toml")
        venv("b/env")
        val a = write("a/test_a.py")
        val b = write("b/test_b.py")

        assertEquals("${window.resolve("a/.venv/bin/python")} /cache/runner.py test_a.py", testsLaunch(a).commandLine)
        assertEquals("${window.resolve("b/env/bin/python")} /cache/runner.py test_b.py", testsLaunch(b).commandLine)
    }

    // problems

    private fun uvSync(root: Path) =
        listOf(
            PythonProblemAction.RunCommand("Run uv sync", root, "uv sync (${root.fileName})", "uv sync"),
            PythonProblemAction.Retry,
            PythonProblemAction.UsePython3(root),
        )

    @Test
    fun `a project without a venv says so, for tests and scripts`() {
        write("m y/pyproject.toml")
        val file = write("m y/test_a.py")
        val root = window.resolve("m y")

        val expected = PythonLaunch.Problem("No virtual environment for m y.", uvSync(root))

        assertEquals(expected, launch(file))
        assertEquals(expected, launch(file, runnable(PythonRunKind.MAIN)))
    }

    @ParameterizedTest
    @CsvSource("false, uv sync (%s)", "true, Install pytest (%s)")
    fun `projects of one name get terminal tabs of their own, named by their path`(
        venv: Boolean,
        tab: String,
    ) {
        val tabs =
            listOf("a/api", "b/api").map { project ->
                write("$project/pyproject.toml")
                if (venv) venv("$project/.venv", pytest = false)
                val actions = problem(write("$project/test_a.py")).actions
                (actions.first() as PythonProblemAction.RunCommand).tab
            }

        assertEquals(listOf(tab.format("a/api"), tab.format("b/api")), tabs)
    }

    @Test
    fun `a venv without a runnable python says so`() {
        write("pyproject.toml")
        write("env/pyvenv.cfg")
        Files.createDirectories(window.resolve("env/bin"))
        Files.createSymbolicLink(window.resolve("env/bin/python"), window.resolve("gone/python3"))
        val file = write("test_a.py")

        assertEquals(
            PythonLaunch.Problem("The virtual environment env has no python.", uvSync(window)),
            launch(file),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["uv.lock", ".venv/pyvenv.cfg"])
    fun `without a pyproject toml there is nothing for uv to sync`(marker: String) {
        write(marker)
        write(".venv/pyvenv.cfg")
        val file = write("test_a.py")

        assertEquals(
            listOf(PythonProblemAction.Retry, PythonProblemAction.UsePython3(window)),
            problem(file).actions,
        )
    }

    @ParameterizedTest
    @CsvSource(
        "true,  true,  Run uv add --dev pytest, uv add --dev pytest",
        "false, true,  Run pip install pytest,  PYTHON -m pip install pytest",
        "false, false, Run uv pip install pytest, uv pip install --python PYTHON pytest",
    )
    fun `a venv without pytest offers the install that fits the project`(
        lock: Boolean,
        pip: Boolean,
        label: String,
        command: String,
    ) {
        if (lock) write("uv.lock")
        venv(".v\$(x)", pytest = false, pip = pip)
        write("m'b/pyproject.toml")
        val file = write("m'b/test_a.py")
        val python = "'" + window.resolve(".v\$(x)/bin/python").toString() + "'"
        // In the root: uv add in a nested folder would make that a project of its own.
        val install =
            PythonProblemAction.RunCommand(
                label,
                window,
                "Install pytest (w)",
                command.replace("PYTHON", python),
            )

        assertEquals(
            PythonLaunch.Problem("pytest is not installed in .v\$(x).", listOf(install, PythonProblemAction.Retry)),
            launch(file),
        )
    }

    @Test
    fun `a launch after the venv appeared runs`() {
        write("pyproject.toml")
        val file = write("test_a.py")
        problem(file)

        venv()

        testsLaunch(file)
    }

    @Test
    fun `python3 is used for a project once chosen, and only for that one`() {
        write("a/pyproject.toml")
        write("b/pyproject.toml")
        val a = write("a/test_a.py")
        val b = write("b/test_b.py")

        tests.usePython3(window.resolve("a"))

        assertEquals("python3 /cache/runner.py test_a.py", testsLaunch(a).commandLine)
        problem(b)
        assertEquals(
            "python3 test_a.py",
            assertIs<PythonLaunch.Terminal>(launch(a, runnable(PythonRunKind.MAIN))).commandLine,
        )
    }

    @Test
    fun `python3 is used for a venv without a python once chosen`() {
        write(".venv/pyvenv.cfg")
        val file = write("test_a.py")

        tests.usePython3(window)

        assertEquals("python3 /cache/runner.py test_a.py", testsLaunch(file).commandLine)
    }

    @Test
    fun `python3 is forgotten once the project has a venv`() {
        write("pyproject.toml")
        val file = write("test_a.py")
        tests.usePython3(window)
        venv()

        assertEquals("${window.resolve(".venv/bin/python")} /cache/runner.py test_a.py", testsLaunch(file).commandLine)
        Files.delete(window.resolve(".venv/pyvenv.cfg"))

        problem(file)
    }

    @Test
    fun `a runner that cannot be written is a problem`() {
        runnerFails = true
        val file = write("test_a.py")

        assertEquals(
            PythonLaunch.Problem(
                // The JDK's message is the path alone.
                "Could not write Thoreau's pytest runner: java.nio.file.AccessDeniedException: /cache/pytest-runner",
                listOf(PythonProblemAction.Retry),
            ),
            launch(file),
        )
        assertIs<PythonLaunch.Terminal>(launch(file, runnable(PythonRunKind.MAIN)))
    }

    @Test
    fun `projects are looked up on a thread of their own`() {
        val file = write("test_a.py")
        val asked = CompletableFuture<String>()
        val tests =
            PythonTests({ runner }, { _, _, _ -> parser }, { _, _ -> }).apply {
                projectFolder = { window }
                dispatch = { asked.complete(Thread.currentThread().name) }
            }

        tests.launchFor(file) {}

        assertEquals("Python tests", asked.get(30, TimeUnit.SECONDS))
    }

    @Test
    fun `a lookup that fails in any way is a problem, answered once`() {
        val file = write("test_a.py")
        runnerThrows = IllegalStateException("boom")
        // As the real executor, which logs what a task throws and goes on.
        lookups = Executor { runCatching { it.run() } }

        LogCapture(PythonTests::class.java.name).use { log ->
            assertEquals(
                PythonLaunch.Problem("Could not look up the project: boom", listOf(PythonProblemAction.Retry)),
                launch(file),
            )
            assertEquals(listOf<Throwable>(runnerThrows!!), log.thrown)
        }
    }

    @Test
    fun `a failure without a message is named by its kind`() {
        val file = write("test_a.py")
        runnerThrows = IllegalStateException()
        lookups = Executor { runCatching { it.run() } }

        assertEquals(
            "Could not look up the project: java.lang.IllegalStateException",
            problem(file).text,
        )
    }

    // window form, navigation

    @Test
    fun `a project opened under a link launches, links, navigates and reruns in the window's form`() {
        venv()
        write("uv.lock")
        val file = write("test_a.py", "\ndef test_x():\n    pass\n")
        val linked = Files.createSymbolicLink(tmp.toRealPath().resolve("link"), window)
        tests
        open = linked

        val request = testsLaunch(linked.resolve("test_a.py"))

        assertEquals(linked, request.folder)
        assertEquals(linked, request.unsavedRoot)
        assertEquals("${linked.resolve(".venv/bin/python")} /cache/runner.py test_a.py", request.commandLine)
        request.parser()
        val (real, _, reported) = parsers.single()
        assertEquals(window, real)
        assertEquals(linked.resolve("test_a.py"), request.resolveLink(file.toString()))
        val id = TestId("test_a.py", "test_x")
        reported[id] = ReportedTest(file, listOf("test_x"), null, file, 9)

        request.navigate!!(id)
        pump()

        assertEquals(listOf(linked.resolve("test_a.py") to 2), opened)
        val rerun = request.rerunFailed!!(listOf(id))
        assertEquals(linked, rerun.folder)
        assertTrue(rerun.commandLine.endsWith("--rerun test_a.py::test_x"))
    }

    @Test
    fun `navigating reads on the lookup executor and opens on the FX thread`() {
        val file = write("test_a.py", "def test_x():\n    pass\n")
        val request = testsLaunch(file)
        val queued = mutableListOf<Runnable>()
        lookups = Executor { queued += it }

        request.navigate!!(TestId("test_a.py", "test_x"))
        request.navigate!!(TestId("gone.py", "test_x"))

        assertEquals(2, queued.size)
        queued.forEach { it.run() }
        assertEquals(emptyList(), opened)
        pump()
        assertEquals(listOf(file to 1), opened, "the gone file opens nothing")
    }
}
