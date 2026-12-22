package dev.sluide.pythontests.run

import dev.sluide.testruns.TestId
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class PythonTestNavigatorTest {
    @TempDir
    lateinit var tmp: Path

    private val folder: Path get() = tmp.toRealPath()

    private val source =
        """
        |import pytest
        |
        |class TestCart:
        |    @pytest.mark.slow
        |    def test_add(self):
        |        pass
        |
        |def test_add():
        |    pass
        """.trimMargin()

    private fun write(
        relative: String,
        text: String = source,
    ): Path = Files.writeString(folder.resolve(relative), text)

    private fun reported(
        file: Path,
        names: List<String>,
        line: Int?,
        definedIn: Path = file,
    ) = ReportedTest(file, names, null, definedIn, line)

    private val id = TestId("test_a.py", "test_add")

    @ParameterizedTest
    @MethodSource("places")
    fun `a test is found where the file defines it now, else where pytest reported it`(
        names: List<String>,
        reportedLine: Int?,
        line: Int,
    ) {
        val file = write("test_a.py")

        assertEquals(
            SourceLocation(file, line),
            PythonTestNavigator.locate(folder, id, reported(file, names, reportedLine)),
        )
    }

    @Test
    fun `an inherited test is at its reported line in the file that defines it`() {
        val file = write("test_a.py")
        val base = write("base.py")

        val test = reported(file, listOf("test_add"), 1, definedIn = base)

        assertEquals(SourceLocation(base, 2), PythonTestNavigator.locate(folder, id, test))
    }

    @Test
    fun `the names of the pytest config count`() {
        write("pytest.ini", "[pytest]\npython_functions = check\n")
        val file = write("test_a.py", "\ndef check_it():\n    pass\n")

        assertEquals(
            SourceLocation(file, 2),
            PythonTestNavigator.locate(folder, id, reported(file, listOf("check_it"), 7)),
        )
    }

    @Test
    fun `a file too large or gone is opened at the reported line`() {
        val large = write("test_large.py", "\ndef test_add():\n    pass\n" + "#".repeat(1 shl 20))
        val gone = folder.resolve("test_gone.py")

        assertEquals(
            SourceLocation(large, 8),
            PythonTestNavigator.locate(folder, id, reported(large, listOf("test_add"), 7)),
        )
        assertEquals(
            SourceLocation(gone, 8),
            PythonTestNavigator.locate(folder, id, reported(gone, listOf("test_add"), 7)),
        )
    }

    @Test
    fun `a file of exactly the limit is still scanned`() {
        val text = "\ndef test_add():\n    pass\n"
        val file = write("test_exact.py", text + "#".repeat((1 shl 20) - text.length))

        assertEquals(SourceLocation(file, 2), locateTest(listOf("test_add"), file))
    }

    @Test
    fun `a named pipe in a file's place is not read`() {
        val pipe = folder.resolve("test_pipe.py")
        check(ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0)

        val location =
            assertTimeoutPreemptively<SourceLocation?>(Duration.ofSeconds(30)) { locateTest(listOf("test_add"), pipe) }

        assertEquals(SourceLocation(pipe, 8), location)
    }

    private fun locateTest(
        names: List<String>,
        file: Path,
    ) = PythonTestNavigator.locate(folder, id, reported(file, names, 7))

    @Test
    fun `an id pytest did not report opens its suite's file, and nothing without one`() {
        val file = write("test_a.py")

        assertEquals(SourceLocation(file, 1), PythonTestNavigator.locate(folder, id, null))
        assertEquals(
            SourceLocation(file, 1),
            PythonTestNavigator.locate(folder.resolve("x"), TestId("$file", "t"), null),
        )
        assertNull(PythonTestNavigator.locate(folder, TestId("test_b.py", "t"), null))
        assertNull(PythonTestNavigator.locate(folder, TestId("a\u0000b", "t"), null))
    }

    companion object {
        @JvmStatic
        fun places() =
            listOf(
                Arguments.of(listOf("test_add"), 99, 8),
                Arguments.of(listOf("TestCart", "test_add"), 99, 5),
                // a name the file no longer has
                Arguments.of(listOf("test_gone"), 3, 4),
                Arguments.of(listOf("test_gone"), null, 1),
                // a class is no test
                Arguments.of(listOf("TestCart"), 6, 7),
            )
    }
}
