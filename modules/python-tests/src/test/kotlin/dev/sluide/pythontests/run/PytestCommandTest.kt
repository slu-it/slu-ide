package dev.sluide.pythontests.run

import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

internal class PytestCommandTest {
    @TempDir
    lateinit var tmp: Path

    private val folder = Path.of("/w/p")

    @ParameterizedTest
    @MethodSource("targets")
    fun `a target is an argument relative to the working folder`(
        target: PytestTarget,
        argument: String?,
    ) {
        assertEquals(argument, pytestArgument(folder, target))
    }

    /**
     * The words a real shell makes of [commandLine]. The script goes through a file written as UTF-8: a JVM under the
     * POSIX locale would mangle non-ASCII text given as a process argument.
     */
    private fun wordsOf(commandLine: String): List<String> {
        val script = Files.writeString(tmp.resolve("script.sh"), "printf '%s\\0' $commandLine\n")
        val process = ProcessBuilder("/bin/sh", script.toString()).redirectErrorStream(true).start()
        val out = process.inputStream.readBytes().toString(Charsets.UTF_8)
        check(process.waitFor(30, TimeUnit.SECONDS))
        return out.split('\u0000').dropLast(1)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "a b", "it's", "say \"hi\"", "\$(echo no)", "`echo no`", "a;echo no", "a|b&c>d<e", "-x", "=ls", "~",
            "*", "[1-2]", "a\nb", "a\\b", "Ünïcode ✓", "\$HOME", "#c",
        ],
    )
    fun `every word of a command line reaches the program unchanged`(hostile: String) {
        val python = "/v $hostile/bin/python"
        // A path of a JVM under the POSIX locale cannot hold non-ASCII names at all.
        val utf8 = System.getProperty("sun.jnu.encoding").equals("UTF-8", ignoreCase = true)
        val inPath = if (utf8 || hostile.all { it.code < 128 }) hostile else "plain"
        val runner = Path.of("/r $inPath/runner.py")
        val arguments = listOf("$hostile/test_a.py::test_x[$hostile]", hostile)

        val run = pytestCommandLine(python, runner, arguments)
        val script = scriptCommandLine(python, folder, folder.resolve(inPath))

        assertEquals(listOf(python, runner.toString()) + arguments, wordsOf(run))
        val relative = if (inPath.startsWith("-")) "./$inPath" else inPath
        assertEquals(listOf(python, relative), wordsOf(script))
    }

    @Test
    fun `a plain command line is not quoted`() {
        assertEquals(
            "python3 /c/runner.py tests/test_a.py::test_x",
            pytestCommandLine("python3", Path.of("/c/runner.py"), listOf("tests/test_a.py::test_x")),
        )
        assertEquals("python3 /c/runner.py", pytestCommandLine("python3", Path.of("/c/runner.py"), emptyList()))
        assertEquals("python3 src/main.py", scriptCommandLine("python3", folder, folder.resolve("src/main.py")))
        assertEquals("python3 /x/main.py", scriptCommandLine("python3", folder, Path.of("/x/main.py")))
    }

    @Test
    fun `the label names pytest and its arguments, cut when long`() {
        assertEquals("pytest", pytestLabel(emptyList()))
        assertEquals("pytest a.py::test_x b.py", pytestLabel(listOf("a.py::test_x", "b.py")))
        assertEquals("pytest " + "a".repeat(193), pytestLabel(listOf("a".repeat(193))))
        assertEquals("pytest " + "a".repeat(192) + "…", pytestLabel(listOf("a".repeat(194))))
        // A character of two halves is not cut between them.
        assertEquals("pytest " + "a".repeat(191) + "…", pytestLabel(listOf("a".repeat(191) + "😀bbb")))
    }

    companion object {
        @JvmStatic
        fun targets() =
            listOf(
                Arguments.of(PytestTarget(Path.of("/w/p/tests/test_a.py")), "tests/test_a.py"),
                Arguments.of(PytestTarget(Path.of("/w/p/tests")), "tests"),
                Arguments.of(PytestTarget(Path.of("/w/p")), null),
                Arguments.of(
                    PytestTarget(Path.of("/w/p/test_a.py"), listOf("TestA", "TestB", "test_x")),
                    "test_a.py::TestA::TestB::test_x",
                ),
                Arguments.of(
                    PytestTarget(Path.of("/w/p/test_a.py"), listOf("test_x"), "1-a::b"),
                    "test_a.py::test_x[1-a::b]",
                ),
                Arguments.of(PytestTarget(Path.of("/w/p/test_a.py"), listOf("test_x"), ""), "test_a.py::test_x[]"),
                // another plugin's item: brackets in its name, no parameter
                Arguments.of(PytestTarget(Path.of("/w/p/t.yaml"), listOf("pays [EUR] 1")), "t.yaml::pays [EUR] 1"),
                Arguments.of(PytestTarget(Path.of("/w/p/-x/test_a.py")), "./-x/test_a.py"),
                Arguments.of(PytestTarget(Path.of("/w/p/@args.py")), "./@args.py"),
                Arguments.of(PytestTarget(Path.of("/w/p2/test_a.py")), "/w/p2/test_a.py"),
                Arguments.of(PytestTarget(Path.of("/w")), "/w"),
            )
    }
}
