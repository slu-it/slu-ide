package dev.sluide.pythontests.editor

import dev.sluide.pythontests.PytestNames
import dev.sluide.pythontests.PythonRunKind
import dev.sluide.pythontests.PythonRunnable
import dev.sluide.pythontests.scanPython
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

/** The labels, the ▶ marks and the menu of a line, over what the real scan makes of a test file. */
class RunnableChoicesTest {
    private val text =
        """
        import pytest

        class TestCart:
            class TestEmpty:
                def test_total(self):
                    assert True

            @pytest.mark.slow
            def test_add(self):
                assert True

            def test_remove(self):
                assert True

        def test_top():
            pass

        if __name__ == "__main__":
            pytest.main()
        """.trimIndent()

    private val runnables = scanPython(text, PytestNames.DEFAULTS)

    private fun labels(
        line: Int,
        fileApplies: Boolean = true,
        found: List<PythonRunnable> = runnables,
    ) = runChoices(found, line, "test_cart.py", fileApplies).map { choice ->
        when (choice) {
            is PythonChoice.Runnable -> choice.mark.label
            PythonChoice.File -> RUN_TESTS_IN_FILE
        }
    }

    @ParameterizedTest(name = "line {0}")
    @CsvSource(
        delimiter = '|',
        value = [
            // A function in a class in a class.
            "5 | Run Test test_total; Run Tests in Class TestEmpty",
            // The decorator line, then the body.
            "7 | Run Test test_add; Run Tests in Class TestCart",
            "9 | Run Test test_add; Run Tests in Class TestCart",
            // The blank line between two tests.
            "10 | Run Tests in Class TestCart",
            "14 | Run Test test_top",
        ],
    )
    fun `the menu offers the innermost test and class of the line, then the file and main`(
        line: Int,
        expected: String,
    ) {
        assertEquals(expected.split("; ") + RUN_TESTS_IN_FILE + "Run test_cart.py", labels(line))
    }

    @Test
    fun `module level offers the file and main`() {
        assertEquals(listOf(RUN_TESTS_IN_FILE, "Run test_cart.py"), labels(0))
    }

    @Test
    fun `without a main block there is no main item, without tests in the file no file item`() {
        val withoutMain = runnables.filter { it.kind != PythonRunKind.MAIN }

        assertEquals(listOf(RUN_TESTS_IN_FILE), labels(0, found = withoutMain))
        assertEquals(listOf("Run test_cart.py"), labels(0, fileApplies = false))
        assertEquals(listOf(RUN_TESTS_IN_FILE), labels(0, found = emptyList()), "before the first scan answered")
        assertEquals(emptyList(), labels(0, fileApplies = false, found = emptyList()))
    }

    @Test
    fun `every runnable has its play mark on its name line, main on its if line`() {
        val marks = playMarks(runnables, "test_cart.py")

        assertEquals(
            mapOf(
                2 to "Run Tests in Class TestCart",
                3 to "Run Tests in Class TestEmpty",
                4 to "Run Test test_total",
                8 to "Run Test test_add",
                11 to "Run Test test_remove",
                14 to "Run Test test_top",
                17 to "Run test_cart.py",
            ),
            marks.mapValues { it.value.label },
        )
        assertEquals(listOf("TestCart", "test_add"), marks[8]?.runnable?.names)
    }

    @Test
    fun `two runnables named on one line give one mark, the narrower one`() {
        val wide = PythonRunnable(PythonRunKind.CLASS, listOf("TestA"), 1, 1..5)
        val narrow = PythonRunnable(PythonRunKind.TEST, listOf("TestA", "test_b"), 1, 1..2)

        assertEquals(narrow, playMarks(listOf(wide, narrow), "a.py")[1]?.runnable)
        assertEquals(narrow, playMarks(listOf(narrow, wide), "a.py")[1]?.runnable)
    }

    @Test
    fun `of two classes holding a line the narrower wins, whichever ends last`() {
        val outer = PythonRunnable(PythonRunKind.CLASS, listOf("TestA"), 2, 2..9)
        val inner = PythonRunnable(PythonRunKind.CLASS, listOf("TestA", "TestB"), 7, 7..9)

        assertEquals(listOf("Run Tests in Class TestB"), labels(8, fileApplies = false, found = listOf(outer, inner)))
        assertEquals(listOf("Run Tests in Class TestB"), labels(8, fileApplies = false, found = listOf(inner, outer)))
    }
}
