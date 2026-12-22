package dev.sluide.pythontests.run

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What one start of python gave: its exit code, what it printed and the events in the report file. */
private class Ran(
    val exit: Int,
    val output: String,
    val lines: List<String>,
) {
    val events: List<JsonNode> = lines.map { JsonMapper.shared().readTree(it) }

    fun named(event: String) = events.filter { it.get("event").stringValue() == event }

    fun outcomes() = named("finished").associate { it.get("id").stringValue() to it.get("outcome").stringValue() }
}

/**
 * runner.py with a real pytest: the python in `SLUIDE_TEST_PYTEST` (one that has pytest); skipped without it. One case
 * per thing the runner does itself.
 */
internal class RunnerScriptRealPytestTest {
    @TempDir
    lateinit var temp: Path

    private lateinit var python: String
    private lateinit var project: Path
    private lateinit var runner: Path

    @BeforeEach
    fun setUp() {
        val configured = System.getenv("SLUIDE_TEST_PYTEST")
        assumeTrue(configured != null, "no SLUIDE_TEST_PYTEST")
        python = checkNotNull(configured)
        project = temp.resolve("project").createDirectories().toRealPath()
        project.resolve("pytest.ini").writeText("[pytest]\n")
        project.resolve("test_p.py").writeText(
            """
            import pytest

            def test_passes():
                pass

            def test_fails():
                assert 0

            @pytest.mark.parametrize("n", [1, 2])
            def test_p(n):
                pass
            """.trimIndent(),
        )
        runner = RunnerScript(temp.resolve("cache")).file()
    }

    private fun start(
        command: List<String>,
        report: Path?,
    ): Ran {
        val output = temp.resolve("output.txt")
        val builder = ProcessBuilder(command).directory(project.toFile()).redirectErrorStream(true)
        builder.redirectOutput(output.toFile())
        builder.environment()["PYTEST_DEBUG_TEMPROOT"] = temp.toString()
        report?.let { builder.environment()[REPORT_VARIABLE] = it.toString() }
        val process = builder.start()
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "python did not end")
        } finally {
            process.destroyForcibly()
        }
        // Not every report is a file: /dev/full gives zeros without end.
        val lines = report?.takeIf { Files.isRegularFile(it) }?.readLines().orEmpty()
        return Ran(process.exitValue(), output.readText(), lines)
    }

    private fun run(
        vararg arguments: String,
        flags: List<String> = emptyList(),
    ): Ran {
        val report = Files.createTempFile(temp, "report", ".jsonl")
        return start(listOf(python) + flags + runner.toString() + arguments, report)
    }

    @Test
    fun `a project with passing, failing and parametrized tests is reported`() {
        val ran = run("test_p.py")

        assertEquals(1, ran.exit, ran.output)
        assertEquals(
            mapOf(
                "test_p.py::test_passes" to "passed",
                "test_p.py::test_fails" to "failed",
                "test_p.py::test_p[1]" to "passed",
                "test_p.py::test_p[2]" to "passed",
            ),
            ran.outcomes(),
        )
        assertEquals(
            1,
            ran
                .named("ended")
                .single()
                .get("exitCode")
                .intValue(),
        )
    }

    @Test
    fun `the session says which config file, rootdir and confcutdir the run has`() {
        val session = run("test_p.py").named("session").single()

        assertEquals("${project.resolve("pytest.ini")}", session.get("inifile").stringValue())
        assertEquals("$project", session.get("rootdir").stringValue())
        assertEquals("$project", session.get("confcutdir").stringValue())
    }

    @Test
    fun `a restart keeps the options and narrows only the node ids`() {
        project.resolve("o::ther.ini").writeText("[pytest]\n")
        project.resolve("-t.py").writeText("def test_dash():\n    pass\n")
        val inifile = project.resolve("o::ther.ini")

        val ran = run(RERUN_ARGUMENT, "-c$inifile", "--rootdir=$project", "./-t.py::test_gone")

        assertEquals(0, ran.exit, ran.output)
        assertEquals(setOf("-t.py::test_dash"), ran.outcomes().keys, ran.output)
        assertEquals(listOf("$inifile", "$inifile"), ran.named("session").map { it.get("inifile").stringValue() })
    }

    @Test
    fun `without pytest's private confcutdir the session still says the config file and rootdir`() {
        project.resolve("conftest.py").writeText(
            """
            def pytest_configure(config):
                del config.known_args_namespace.confcutdir
            """.trimIndent(),
        )

        val ran = run("test_p.py")

        val session = ran.named("session").single()
        assertEquals("${project.resolve("pytest.ini")}", session.get("inifile").stringValue())
        assertEquals("$project", session.get("rootdir").stringValue())
        assertTrue(session.get("confcutdir").isNull, ran.lines.toString())
    }

    /** pytest-xdist ends with 5, "no tests", where pytest alone says a node id is unknown (seen with 3.6.1). */
    @Test
    fun `a rerun under xdist of a test that is gone runs its file`() {
        assumeTrue(start(listOf(python, "-c", "import xdist"), report = null).exit == 0, "no pytest-xdist")

        val ran = run(RERUN_ARGUMENT, "-n2", "test_p.py::test_gone")

        assertEquals(2, ran.named("run").size, ran.output)
        assertEquals(4, ran.outcomes().size, ran.output)
    }

    @Test
    fun `a rerun of tests the project deselects runs no others in their place`() {
        project.resolve("pytest.ini").writeText("[pytest]\naddopts = -k nothing\n")

        val ran = run(RERUN_ARGUMENT, "test_p.py::test_p[1]")

        assertEquals(0, ran.exit, ran.output)
        assertEquals(1, ran.named("run").size, ran.output)
        assertEquals(emptyMap(), ran.outcomes())
    }

    @Test
    fun `a restart does not pass the project's addopts a second time`() {
        project.resolve("pytest.ini").writeText("[pytest]\naddopts = -k nothing\n")

        val ran = run(RERUN_ARGUMENT, "test_p.py::gone[1]")

        assertEquals(0, ran.exit, ran.output)
        // The case, the test, the file.
        assertEquals(3, ran.named("run").size, ran.output)
    }

    @Test
    fun `no tests is success`() {
        project.resolve("test_none.py").writeText("")

        val ran = run("test_none.py")

        assertEquals(0, ran.exit, ran.output)
        assertEquals(
            5,
            ran
                .named("ended")
                .single()
                .get("exitCode")
                .intValue(),
        )
    }

    @Test
    fun `a rerun of a case that is gone runs the tests with all their cases`() {
        val ran = run(RERUN_ARGUMENT, "test_p.py::test_p[9]", "test_p.py::test_passes", flags = listOf("-B"))

        assertEquals(0, ran.exit, ran.output)
        assertEquals(2, ran.named("run").size, ran.output)
        assertEquals(
            setOf("test_p.py::test_p[1]", "test_p.py::test_p[2]", "test_p.py::test_passes"),
            ran.outcomes().keys,
        )
        assertEquals(1, ran.output.lines().count { it.startsWith("Thoreau: ") }, ran.output)
    }

    @Test
    fun `a rerun keeps python's flags`() {
        project.resolve("test_flags.py").writeText(
            """
            import pathlib, sys

            def test_flags():
                pathlib.Path("flags.txt").write_text(str(sys.flags.dont_write_bytecode))
            """.trimIndent(),
        )

        val ran = run(RERUN_ARGUMENT, "test_flags.py::test_flags[gone]", flags = listOf("-B"))

        assertEquals(0, ran.exit, ran.output)
        assertEquals("1", project.resolve("flags.txt").readText())
    }

    @Test
    fun `a rerun of a test that is gone runs its file, once`() {
        val ran = run(RERUN_ARGUMENT, "test_p.py::test_gone", "test_p.py::test_gone_too")

        assertEquals(1, ran.exit, ran.output)
        assertEquals(2, ran.named("run").size, ran.output)
        assertEquals(4, ran.outcomes().size)
    }

    @Test
    fun `a rerun of a file that is gone gives up with pytest's exit code`() {
        val ran = run(RERUN_ARGUMENT, "gone.py::test_x[1]")

        assertEquals(4, ran.exit, ran.output)
        assertEquals(3, ran.named("run").size, ran.output)
        assertEquals(2, ran.output.lines().count { it.startsWith("Thoreau: ") }, ran.output)
    }

    @Test
    fun `without the rerun argument a missing case is pytest's error`() {
        val ran = run("test_p.py::test_p[9]")

        assertEquals(4, ran.exit, ran.output)
        assertEquals(1, ran.named("run").size)
        assertTrue(ran.output.lines().none { it.startsWith("Thoreau: ") }, ran.output)
    }

    @Test
    fun `the texts of one test keep their ends and fit into a report line`() {
        project.resolve("test_big.py").writeText(
            """
            import sys

            def test_big():
                print("\U0001F600" * 3_000_000 + "OUTPUT END")
                raise ValueError("\U0001F600" * 1_500_000 + "FAILURE END")

            def test_big_output():
                print("x" * 3_000_000 + "OUTPUT END")
            """.trimIndent(),
        )

        val ran = run("test_big.py")

        assertTrue(ran.lines.all { it.length < 16 * 1024 * 1024 }, ran.lines.map { it.length }.toString())
        val (failed, printed) = ran.named("finished")
        val failure =
            failed
                .get("failures")
                .get(0)
                .get("text")
                .stringValue()
        assertTrue("characters cut" in failure && failure.trimEnd().contains("FAILURE END"), failure.take(100))
        // The failure comes first: it used the whole budget, so the output's end has no room left.
        assertTrue(failed.get("output").toList().sumOf { it.get("text").stringValue().length } < 200)
        val output =
            printed
                .get("output")
                .get(0)
                .get("text")
                .stringValue()
        assertTrue("characters cut" in output && output.endsWith("OUTPUT END\n"), output.take(100))
        assertTrue(output.length in 2_000_000..2 * 1024 * 1024, output.length.toString())
    }

    @Test
    fun `a flood of subtests stays within a report line`() {
        project.resolve("test_subs.py").writeText(
            """
            import unittest

            class Many(unittest.TestCase):
                def test_many(self):
                    for i in range(60_000):
                        with self.subTest("case", i=i):
                            self.assertNotEqual(i, 59_999)
            """.trimIndent(),
        )

        val ran = run("test_subs.py")

        assertTrue(ran.lines.all { it.length < 4 * 1024 * 1024 }, ran.lines.map { it.length }.toString())
        val finished = ran.named("finished").single()
        assertEquals("failed", finished.get("outcome").stringValue())
        // Before pytest 9 the first failing subTest is the test's failure and no subtest is reported.
        val subtests = finished.get("subtests").toList()
        if (subtests.isNotEmpty()) {
            assertTrue(subtests.any { it.get("outcome").stringValue() == "failed" }, "the failed one is kept")
            assertTrue(finished.get("output").any { it.get("title").stringValue().endsWith("subtests left out") })
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a test sees the environment, path and arguments that python -m pytest gives it`(restarted: Boolean) {
        // A conftest that changes a variable: the second start of a rerun must not see the first one's change.
        project.resolve("conftest.py").writeText(
            """
            import os

            os.environ["DB"] = os.environ.get("DB", "app") + "_test"
            """.trimIndent(),
        )
        project.resolve("test_env.py").writeText(
            """
            import json, os, pathlib, sys

            def test_env():
                seen = {"path": sys.path[0], "argv": sys.argv, "environment": dict(os.environ)}
                pathlib.Path("seen.json").write_text(json.dumps(seen))
            """.trimIndent(),
        )
        val seen = { JsonMapper.shared().readTree(project.resolve("seen.json").readText()) }

        // For a restart, a case that does not exist: the second start runs the test without it.
        val argument = if (restarted) "test_env.py::test_env" else "test_env.py"
        start(listOf(python, "-m", "pytest", argument), report = null)
        val module = seen()
        val ran = if (restarted) run(RERUN_ARGUMENT, "test_env.py::test_env[gone]") else run(argument)

        assertEquals(if (restarted) 2 else 1, ran.named("run").size, ran.output)
        assertEquals(module, seen())
    }

    private fun yamlItems(vararg names: String) {
        project.resolve("conftest.py").writeText(
            """
            import pytest

            class Yaml(pytest.File):
                def collect(self):
                    for name in self.path.read_text().splitlines():
                        yield Item.from_parent(self, name=name)

            class Item(pytest.Item):
                def runtest(self):
                    assert self.name.endswith("2")

            def pytest_collect_file(file_path, parent):
                if file_path.suffix == ".yaml":
                    return Yaml.from_parent(parent, path=file_path)
            """.trimIndent(),
        )
        project.resolve("t.yaml").writeText(names.joinToString("\n"))
    }

    @Test
    fun `an item that is no function keeps its whole name, and pytest takes its node id back`() {
        yamlItems("pays [EUR] 1", "pays [EUR] 2", "owes [EUR]")

        val ran = run("t.yaml")

        val started = ran.named("started")
        assertEquals(
            listOf("pays [EUR] 1", "pays [EUR] 2", "owes [EUR]"),
            started.map { it.get("names").get(0).stringValue() },
        )
        assertTrue(started.all { it.get("param").isNull }, ran.lines.toString())
        // What Rerun Failed passes for such an item.
        assertEquals(mapOf("t.yaml::pays [EUR] 1" to "failed"), run(RERUN_ARGUMENT, "t.yaml::pays [EUR] 1").outcomes())
    }

    @Test
    fun `a rerun of an item that is gone runs its file, not a name cut at its bracket`() {
        yamlItems("pays 2")

        val ran = run(RERUN_ARGUMENT, "t.yaml::pays [EUR] 1")

        assertEquals(setOf("t.yaml::pays 2"), ran.outcomes().keys, ran.output)
        assertEquals(2, ran.named("run").size, ran.output)
    }

    @Test
    fun `the group xdist puts behind a node id is no part of a name`() {
        assumeTrue(start(listOf(python, "-c", "import xdist"), report = null).exit == 0, "no pytest-xdist")
        project.resolve("test_g.py").writeText(
            """
            import pytest

            @pytest.mark.xdist_group("grp")
            @pytest.mark.parametrize("n", ["a@b"])
            def test_p(n):
                pass

            @pytest.mark.xdist_group("grp")
            def test_q():
                pass
            """.trimIndent(),
        )

        val ran = run("-n", "2", "--dist", "loadgroup", "test_g.py")

        assertEquals(
            setOf(listOf("test_p") to "a@b", listOf("test_q") to null),
            ran
                .named("started")
                .map { started ->
                    val names = started.get("names").toList().map { it.stringValue() }
                    names to started.get("param").takeUnless { it.isNull }?.stringValue()
                }.toSet(),
            ran.output,
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["/dev/full", "missing/report.jsonl"])
    fun `a report that cannot be written does not change the run, and the output says so`(report: String) {
        val path = temp.resolve(report)
        assumeTrue(report != "/dev/full" || Files.exists(path), "no /dev/full")

        val ran = start(listOf(python, runner.toString(), "test_p.py"), path)

        assertEquals(1, ran.exit, ran.output)
        assertTrue("1 failed, 3 passed" in ran.output, ran.output)
        assertTrue("Traceback" !in ran.output && "INTERNALERROR" !in ran.output, ran.output)
        val reason = if (report == "/dev/full") "No space left on device" else "No such file or directory"
        assertEquals(
            listOf("Thoreau: the test results could not be written: $reason"),
            ran.output.lines().filter { it.startsWith("Thoreau: ") },
            ran.output,
        )
    }

    @Test
    fun `a collection error that cannot be printed stays pytest's error`() {
        project.resolve("conftest.py").writeText(
            """
            import pytest

            class Unprintable:
                def toterminal(self, writer):
                    raise ValueError("cannot print")

            class Broken(pytest.File):
                def collect(self):
                    raise RuntimeError("broken")

                def repr_failure(self, excinfo):
                    return Unprintable()

            def pytest_collect_file(file_path, parent):
                if file_path.suffix == ".yaml":
                    return Broken.from_parent(parent, path=file_path)
            """.trimIndent(),
        )
        project.resolve("t.yaml").writeText("a")

        val ran = run()
        val plain = start(listOf(python, "-m", "pytest"), report = null)

        assertEquals(plain.exit, ran.exit, ran.output)
        assertEquals("INTERNALERROR" in plain.output, "INTERNALERROR" in ran.output, ran.output)
        assertEquals(1, ran.named("collectionFailed").size, ran.lines.toString())
    }

    @Test
    fun `a test whose texts cannot be reported still ends with its outcome`() {
        project.resolve("conftest.py").writeText(
            """
            import pytest

            class Unprintable:
                def __str__(self):
                    raise ValueError("no text")

            @pytest.hookimpl(hookwrapper=True)
            def pytest_runtest_makereport(item, call):
                outcome = yield
                outcome.get_result().sections.append(("odd", Unprintable()))
            """.trimIndent(),
        )

        val ran = run("test_p.py::test_passes")

        assertEquals(0, ran.exit, ran.output)
        assertEquals(mapOf("test_p.py::test_passes" to "passed"), ran.outcomes(), ran.lines.toString())
        assertEquals(1, ran.named("reporterError").size)
    }

    /** The length of the texts of each `finished` event's captured output, and whether one says it was cut. */
    private fun Ran.outputLengths() =
        named("finished").map { finished ->
            finished.get("output").toList().sumOf { it.get("text").stringValue().length }
        }

    @Test
    fun `passed tests print until the run's budget for them is used up, failed ones have their own`() {
        project.resolve("test_many.py").writeText(
            """
            import pytest

            @pytest.mark.parametrize("n", range(36))
            def test_passes(n):
                print("x" * (1 << 20) + "END")

            def test_fails():
                print("y" * (1 << 20) + "END")
                assert 0
            """.trimIndent(),
        )

        val ran = run("test_many.py")

        val lengths = ran.outputLengths()
        assertTrue(lengths.take(31).all { it > 1 shl 20 }, lengths.toString())
        assertTrue(lengths.subList(32, 36).all { it in 3000..5000 }, lengths.toString())
        assertTrue(lengths.last() > 1 shl 20, lengths.toString())
        val last =
            ran
                .named("finished")[35]
                .get("output")
                .get(0)
                .get("text")
                .stringValue()
        assertTrue("characters cut" in last && last.endsWith("END\n"), last.take(100))
    }

    @Test
    fun `the other outcomes share a budget of their own, past which a test keeps the end of its texts`() {
        project.resolve("test_many.py").writeText(
            """
            import pytest

            @pytest.mark.parametrize("n", range(5))
            def test_fails(n):
                print("y" * 100_000 + "END")
                assert 0

            def test_passes():
                print("x" * 100_000 + "END")
            """.trimIndent(),
        )
        // The real budget is 128 Mi characters, too much for a test: the same code with a smaller one.
        val small =
            "import sys; sys.path.insert(0, sys.argv.pop(1)); import runner; runner.OTHER_TEXT = 250_000; " +
                "sys.exit(runner.main())"
        val report = Files.createTempFile(temp, "report", ".jsonl")

        val ran = start(listOf(python, "-B", "-c", small, runner.parent.toString(), "test_many.py"), report)

        val lengths = ran.outputLengths()
        assertTrue(lengths.take(2).all { it > 100_000 }, ran.output.takeLast(2000) + lengths)
        assertTrue(lengths.subList(3, 5).all { it < 5000 }, lengths.toString())
        assertTrue(lengths.last() > 100_000, lengths.toString())
    }

    /** Groups of tests as pytest-describe makes them: a function collected as a module of its own, in the file. */
    private fun describeBlocks() {
        project.resolve("conftest.py").writeText(
            """
            import types

            import pytest

            class Block(pytest.Module):
                def _getobj(self):
                    module = types.ModuleType(self.name)
                    module.__dict__.update(self.function())
                    return module

                def funcnamefilter(self, name):
                    return name.startswith("it_")

            def pytest_pycollect_makeitem(collector, name, obj):
                if name.startswith("describe_"):
                    nodeid = collector.nodeid + "::" + name
                    block = Block.from_parent(collector, path=collector.path, nodeid=nodeid)
                    block.name, block.function = name, obj
                    return block
            """.trimIndent(),
        )
        project.resolve("base.py").writeText(
            """
            class Base:
                def test_inherited(self):
                    pass
            """.trimIndent(),
        )
        project.resolve("test_d.py").writeText(
            """
            import pytest
            from base import Base

            def describe_a():
                def it_works():
                    assert 0

                return locals()

            def describe_b():
                def it_works():
                    pass

                @pytest.mark.parametrize("n", ["x [y]"])
                def it_takes(n):
                    pass

                def describe_nested():
                    def it_works():
                        pass

                    return locals()

                return locals()

            class TestHeir(Base):
                pass
            """.trimIndent(),
        )
    }

    /** Each started test's names and case, with the node id Rerun Failed builds of them. */
    private fun Ran.started() =
        named("started").map { started ->
            val names = started.get("names").toList().map { it.stringValue() }
            val param = started.get("param").takeUnless { it.isNull }?.stringValue()
            val rerun = "test_d.py::" + names.joinToString("::") + param?.let { "[$it]" }.orEmpty()
            Triple(names, param, rerun)
        }

    @Test
    fun `groups of another plugin are part of a test's names, and their node ids run it again`() {
        describeBlocks()

        val ran = run("test_d.py")

        val started = ran.started()
        assertEquals(
            setOf(
                listOf("describe_a", "it_works") to null,
                listOf("describe_b", "it_works") to null,
                listOf("describe_b", "it_takes") to "x [y]",
                listOf("describe_b", "describe_nested", "it_works") to null,
                listOf("TestHeir", "test_inherited") to null,
            ),
            started.map { it.first to it.second }.toSet(),
            ran.output,
        )
        val again = run(RERUN_ARGUMENT, *started.map { it.third }.toTypedArray())
        assertEquals(1, again.named("run").size, again.output)
        assertEquals(ran.outcomes(), again.outcomes())
    }
}
