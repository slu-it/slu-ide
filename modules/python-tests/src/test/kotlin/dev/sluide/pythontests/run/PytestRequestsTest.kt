package dev.sluide.pythontests.run

import dev.sluide.testruns.TestEvent
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestOutputParser
import dev.sluide.testruns.TestRunRequest
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

internal class PytestRequestsTest {
    @TempDir
    lateinit var tmp: Path

    private val base: Path get() = tmp.toRealPath()

    /** The window's project folder, a link when a test makes it one, and its member folder, the working folder. */
    private val window: Path get() = base.resolve("w")
    private val folder: Path get() = window.resolve("m")

    private val runner = Path.of("/cache/runner.py")

    private val navigated = mutableListOf<Pair<TestId, ReportedTest?>>()

    /** What each parser was made with. */
    private val parsers = mutableListOf<Triple<Path, String, ReportedTests>>()

    private val parser =
        object : TestOutputParser {
            override fun line(line: String) = emptyList<TestEvent>()

            override fun ended(exitCode: Int) = emptyList<TestEvent>()
        }

    private fun write(relative: String): Path {
        val file = base.resolve(relative)
        Files.createDirectories(file.parent)
        return Files.writeString(file, "")
    }

    private fun requests(
        window: Path = this.window,
        folder: Path = this.folder,
    ): PytestRequests {
        Files.createDirectories(folder)
        return PytestRequests(
            ProjectPaths(window, folder),
            "/v/bin/python",
            ".venv",
            runner,
            { real, python, tests ->
                parsers += Triple(real, python, tests)
                parser
            },
            { id, test -> navigated += id to test },
        )
    }

    /** The request and the tests its parser is given. */
    private fun started(
        target: PytestTarget = PytestTarget(folder.resolve("test_a.py")),
    ): Pair<TestRunRequest, ReportedTests> {
        val request = requests().request(target)
        assertSame(parser, request.parser())
        return request to parsers.last().third
    }

    private fun arguments(request: TestRunRequest) =
        request.commandLine.removePrefix("/v/bin/python /cache/runner.py").trim()

    @Test
    fun `a request runs the runner in the working folder and reads its report`() {
        val (request, _) = started(PytestTarget(folder.resolve("t/test_a.py"), listOf("test_x")))

        assertEquals("pytest t/test_a.py::test_x", request.label)
        assertEquals(folder, request.folder)
        assertEquals(folder, request.unsavedRoot)
        assertEquals("/v/bin/python /cache/runner.py t/test_a.py::test_x", request.commandLine)
        assertEquals(REPORT_VARIABLE, request.reportVariable)
        assertEquals("Test", request.verb)
        assertEquals(Triple(folder, ".venv", parsers.single().third), parsers.single())
    }

    @Test
    fun `the working folder itself gets no argument`() {
        val (request, _) = started(PytestTarget(folder))

        assertEquals("pytest", request.label)
        assertEquals("/v/bin/python /cache/runner.py", request.commandLine)
    }

    @Test
    fun `each request has its own reported tests, which its reruns share`() {
        val (first, tests) = started()
        val (_, other) = started()
        assertNotSame(tests, other)

        val rerun = first.rerunFailed!!(listOf(TestId("test_a.py", "test_x")))
        rerun.parser()

        assertSame(tests, parsers.last().third)
        rerun.rerunFailed!!(listOf(TestId("test_a.py", "test_x"))).parser()
        assertSame(tests, parsers.last().third)
    }

    @Test
    fun `a rerun passes the first run's settings, which its label does not show`() {
        val (request, tests) = started()
        val inifile = write("w/pytest.ini")
        tests.settings = RunSettings(inifile, window, window)
        val file = folder.resolve("test_a.py")
        tests[TestId("test_a.py", "test_x")] = ReportedTest(file, listOf("test_x"), null, file, 1)
        val ids = listOf(TestId("test_a.py", "test_x"))

        val rerun = request.rerunFailed!!(ids)

        assertEquals("--rerun -c$inifile --rootdir=$window test_a.py::test_x", arguments(rerun))
        assertEquals("pytest test_a.py::test_x", rerun.label)
        // The rerun's own run keeps them; the request's run anew asks pytest again.
        rerun.parser()
        assertEquals(RunSettings(inifile, window, window), tests.settings)
        assertEquals(arguments(rerun), arguments(rerun.rerunFailed!!(ids)))
        request.parser()
        assertNull(tests.settings)
    }

    @Test
    fun `a rerun after a run without a config keeps out the one beside a failed test`() {
        val (request, tests) = started()
        tests.settings = RunSettings(null, window, null)
        write("w/m/pytest.ini")
        val file = write("w/m/test_a.py")
        tests[TestId("test_a.py", "test_x")] = ReportedTest(file, listOf("test_x"), null, file, 1)

        val rerun = request.rerunFailed!!(listOf(TestId("test_a.py", "test_x")))

        assertEquals("--rerun -c/dev/null --rootdir=$window test_a.py::test_x", arguments(rerun))
    }

    @Test
    fun `rerun failed passes the exact cases of the reported tests, else the suite's file`() {
        val (request, tests) = started()
        val file = folder.resolve("t/test_a.py")
        tests[TestId("t/test_a.py", "TestA::test_x[a b]")] =
            ReportedTest(file, listOf("TestA", "test_x"), "a b", file, 1)
        tests[TestId("/o/test_o.py", "test_o")] =
            ReportedTest(base.resolve("o/test_o.py"), listOf("test_o"), null, base.resolve("o/test_o.py"), 1)

        val rerun =
            request.rerunFailed!!(
                listOf(
                    TestId("t/test_a.py", "TestA::test_x[a b]"),
                    TestId("t/test_b.py", "test_unknown"),
                    TestId("/o/test_o.py", "test_o"),
                    TestId("t/test_b.py", "test_other"),
                ),
            )

        val outside = base.resolve("o/test_o.py")
        assertEquals(
            "--rerun 't/test_a.py::TestA::test_x[a b]' t/test_b.py $outside::test_o",
            arguments(rerun),
        )
        assertEquals("pytest t/test_a.py::TestA::test_x[a b] t/test_b.py $outside::test_o", rerun.label)
    }

    @ParameterizedTest
    @CsvSource("0, false", "1, true")
    fun `a rerun above the limit drops the cases`(
        over: Int,
        dropped: Boolean,
    ) {
        // Two cases; the second one's parameter makes up the rest of the line.
        val (request, tests) = started()
        val file = folder.resolve("test_a.py")
        val ids = listOf(TestId("test_a.py", "a"), TestId("test_a.py", "b"))
        tests[ids[0]] = ReportedTest(file, listOf("test_x"), "1", file, 1)
        tests[ids[1]] = ReportedTest(file, listOf("test_x"), "", file, 1)
        val short = request.rerunFailed!!(ids).commandLine
        tests[ids[1]] = ReportedTest(file, listOf("test_x"), "p".repeat(102_400 - short.length + over), file, 1)

        val line = request.rerunFailed!!(ids).commandLine

        val expected = if (dropped) "--rerun test_a.py::test_x" else null
        if (expected != null) {
            assertEquals("/v/bin/python /cache/runner.py $expected", line)
        } else {
            assertEquals(102_400, line.length)
        }
    }

    @ParameterizedTest
    @CsvSource("0, false", "1, true")
    fun `a rerun still above the limit without the cases runs the files`(
        over: Int,
        dropped: Boolean,
    ) {
        val (request, tests) = started()
        val file = folder.resolve("test_a.py")
        val ids = listOf(TestId("test_a.py", "a"), TestId("test_a.py", "b"))
        val name = "test_" + "n".repeat(10)
        tests[ids[0]] = ReportedTest(file, listOf("test_x"), "1", file, 1)
        tests[ids[1]] = ReportedTest(file, listOf(name), "p".repeat(200_000), file, 1)
        // The line without the cases, then with the second name stretched to reach the limit.
        val short = "/v/bin/python /cache/runner.py --rerun test_a.py::test_x test_a.py::$name"
        tests[ids[1]] =
            ReportedTest(file, listOf(name + "n".repeat(102_400 - short.length + over)), "p".repeat(200_000), file, 1)

        val line = request.rerunFailed!!(ids).commandLine

        if (dropped) {
            assertEquals("/v/bin/python /cache/runner.py --rerun test_a.py", line)
        } else {
            assertEquals(102_400, line.length)
        }
    }

    @Test
    fun `a rerun whose files alone are above the limit repeats the original request`() {
        val (request, tests) = started()
        val ids =
            (0 until 600).map { i ->
                val id = TestId("t", "test_$i")
                val file = folder.resolve("test_$i" + "n".repeat(200) + ".py")
                tests[id] = ReportedTest(file, listOf("test_x"), null, file, 1)
                id
            }

        val rerun = request.rerunFailed!!(ids)

        assertSame(request, rerun)
        // From a rerun's results too.
        assertSame(request, request.rerunFailed!!(ids.take(1)).rerunFailed!!(ids))
    }

    @Test
    fun `the limit counts bytes, not characters`() {
        val (request, tests) = started()
        val file = folder.resolve("test_a.py")
        val ids = listOf(TestId("test_a.py", "a"), TestId("test_a.py", "b"))
        ids.forEachIndexed { i, id ->
            tests[id] =
                ReportedTest(file, listOf("test_x"), "$i" + "é".repeat(30_000), file, 1)
        }

        assertEquals("--rerun test_a.py::test_x", arguments(request.rerunFailed!!(ids)))
    }

    @ParameterizedTest
    @ValueSource(strings = ["t/test_a.py", "t/../t/test_a.py", "ABSOLUTE", "../shared/x.py"])
    fun `a link of the output resolves to a file below the window folder`(text: String) {
        val file = write("w/m/t/test_a.py")
        val shared = write("w/shared/x.py")
        val (request, _) = started()

        val expected = if (text.startsWith("..")) shared else file

        assertEquals(expected, request.resolveLink(if (text == "ABSOLUTE") "$file" else text))
    }

    @ParameterizedTest
    @ValueSource(strings = ["t", "gone.py", "../../secret.py", "OUTSIDE", "a\u0000b", ""])
    fun `a link that is no file of the window folder resolves to nothing`(text: String) {
        write("w/m/t/test_a.py")
        val secret = write("secret.py")
        val (request, _) = started()

        assertNull(request.resolveLink(if (text == "OUTSIDE") "$secret" else text))
    }

    @Test
    fun `a project opened under a link runs, links and reruns in the window's form`() {
        val file = write("real/m/test_a.py")
        val inherited = write("real/base.py")
        val linked = Files.createSymbolicLink(base.resolve("link"), base.resolve("real"))
        val request = requests(linked, linked.resolve("m")).request(PytestTarget(linked.resolve("m/test_a.py")))
        request.parser()
        val (real, _, tests) = parsers.single()

        assertEquals(base.resolve("real/m"), real, "the parser gets the real path")
        assertEquals(linked.resolve("m"), request.folder)
        assertEquals(linked.resolve("m/test_a.py"), request.resolveLink("test_a.py"))
        assertEquals(linked.resolve("m/test_a.py"), request.resolveLink("$file"))
        assertEquals(linked.resolve("base.py"), request.resolveLink("$inherited"))

        tests[TestId("test_a.py", "test_x")] = ReportedTest(file, listOf("test_x"), null, inherited, 1)
        val rerun = request.rerunFailed!!(listOf(TestId("test_a.py", "test_x")))
        assertEquals("--rerun test_a.py::test_x", arguments(rerun))
        // pytest is given its own real paths back.
        val inifile = write("real/pytest.ini")
        tests.settings = RunSettings(inifile, base.resolve("real"), null)
        assertEquals(
            "--rerun -c$inifile --rootdir=${base.resolve("real")} test_a.py::test_x",
            arguments(request.rerunFailed!!(listOf(TestId("test_a.py", "test_x")))),
        )
        assertEquals(linked.resolve("m"), rerun.folder)
    }

    @Test
    fun `a path keeps the window's form when the working folder is a link to elsewhere`() {
        val file = write("elsewhere/test_a.py")
        Files.createDirectories(window)
        Files.createSymbolicLink(folder, base.resolve("elsewhere"))

        assertEquals(folder.resolve("test_a.py"), ProjectPaths(window, folder).of(file))
    }

    @Test
    fun `navigating hands the reported test on`() {
        val (request, tests) = started()
        val test = ReportedTest(folder, listOf("test_x"), null, folder, 1)
        tests[TestId("a", "b")] = test

        request.navigate!!(TestId("a", "b"))
        request.navigate!!(TestId("a", "c"))

        assertEquals(listOf(TestId("a", "b") to test, TestId("a", "c") to null), navigated)
    }
}
