package dev.sluide.pythontests

import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PytestNamesTest {
    private fun files(vararg patterns: String) = PytestNames(patterns.toList(), emptyList(), emptyList())

    // recordings/config-values-and-files.txt, "python_files matching"
    @ParameterizedTest
    @CsvSource(
        delimiter = ';',
        value = [
            "*.py; /s/check_root.py; true",
            "check_*.py; /s/tests/unit/check_b.py; true",
            "check_*.py; /s/tests/test_a.py; false",
            "check_*; /s/check_root.py; true",
            "check_a; /s/tests/check_a.py; false",
            "tests/check_*.py; /s/other/tests/check_c.py; true",
            "tests/check_*.py; /s/check_root.py; false",
            "tests/*.py; /s/tests/unit/check_b.py; true",
            "tests/**/check_*.py; /s/tests/unit/check_b.py; true",
            "tests/**/check_*.py; /s/tests/check_a.py; false",
            "./check_root.py; /s/check_root.py; false",
            "tests/; /s/tests/check_a.py; false",
            "*; /s/tests/testx.py; true",
            "*; /s/notes.txt; false",
            "*; /s/stub.pyi; false",
            "*.pyi; /s/stub.pyi; false",
            "*.PY; /s/a.PY; false",
            "check_?.py; /s/check_a.py; true",
            "check_?.py; /s/check_ab.py; false",
            "check_[ab].py; /s/check_b.py; true",
            "check_[ab].py; /s/check_c.py; false",
            "check_[a-c].py; /s/check_b.py; true",
            "check_[a-c].py; /s/check_d.py; false",
            "[!t]*.py; /s/check_a.py; true",
            "[!t]*.py; /s/test_a.py; false",
            "[^t]*.py; /s/test_a.py; true",
            "[]x]a.py; /s/]a.py; true",
            "[a.py; /s/[a.py; true",
            "a[-]b.py; /s/a-b.py; true",
            "TEST_*.py; /s/test_a.py; false",
            "/s/tests/*.py; /s/tests/check_a.py; true",
            "/tests/*.py; /s/tests/check_a.py; false",
            "a*a; /s/a.py; false",
            "*.py; /s/.py; false",
            "*.py; /s/..py; true",
            "[!t]*.py; /s/!x.py; true",
            "check.py*; /s/check.py; true",
            "check.py**; /s/check.py; true",
            "check.py?; /s/check.py; false",
            "check_[ab].py; /s/check_a.py; true",
            "check_[abd].py; /s/check_c.py; false",
            "[!]]a.py; /s/xa.py; true",
            "[!]]a.py; /s/]a.py; false",
            "a[x-]b.py; /s/a-b.py; true",
            "*a.py[; /s/a.py[; false",
            "a[; /s/a[; false",
            "a[!; /s/a[!; false",
        ],
    )
    fun `python_files is a case-sensitive glob on the name, or with a slash on the end of the path`(
        pattern: String,
        path: String,
        collected: Boolean,
    ) {
        assertEquals(collected, files(pattern).collects(Path.of(path)))
    }

    @Test
    fun `an unclosed bracket at the end is itself, and the root is no test file`() {
        val names = PytestNames(emptyList(), emptyList(), listOf("a[", "b[!"))

        assertTrue(names.isTestFunction("a["))
        assertTrue(names.isTestFunction("b[!"))
        assertFalse(files("*").collects(Path.of("/")))
    }

    @Test
    fun `any of several file patterns will do`() {
        val names = files("a_*.py", "b_*.py")

        assertTrue(names.collects(Path.of("/s/b_x.py")))
        assertFalse(names.collects(Path.of("/s/c_x.py")))
    }

    @Test
    fun `the defaults collect test_ and _test files`() {
        val collected =
            listOf("test_a.py", "a_test.py", "test_.py", "atest.py", "test_a.pyw", "testx.py")
                .filter { PytestNames.DEFAULTS.collects(Path.of("/s", it)) }

        assertEquals(listOf("test_a.py", "a_test.py", "test_.py"), collected)
    }

    // recordings/config-names.txt
    @ParameterizedTest
    @CsvSource(
        delimiter = ';',
        value = [
            "test; test; true",
            "test; testb; true",
            "test; _test_f; false",
            "test; Test_d; false",
            "check_*; check_e; true",
            "check_*; check; false",
            "*_test; a_test; true",
            "test_[ab]; test_a; true",
            "test_[ab]; test_c; false",
            "tes?; test; true",
            "tes?; tests; false",
            "tes?; tes😀; true",
            "*; anything; true",
            "*_test; a_tests; false",
        ],
    )
    fun `class and function names are prefixes, or globs with a star, question mark or bracket`(
        option: String,
        name: String,
        matches: Boolean,
    ) {
        val names = PytestNames(emptyList(), listOf(option), listOf(option))

        assertEquals(matches, names.isTestClass(name), "class")
        assertEquals(matches, names.isTestFunction(name), "function")
    }

    @Test
    fun `a glob is not tried on a name over 200 characters, a prefix is`() {
        val glob = PytestNames(emptyList(), emptyList(), listOf("*_x"))
        val prefix = PytestNames(emptyList(), emptyList(), listOf("a"))

        assertTrue(glob.isTestFunction("a".repeat(198) + "_x"))
        assertFalse(glob.isTestFunction("a".repeat(199) + "_x"))
        assertTrue(prefix.isTestFunction("a".repeat(5_000)))
    }

    @Test
    fun `classes and functions have their own options`() {
        val names = PytestNames(emptyList(), listOf("Check"), listOf("it_"))

        assertTrue(names.isTestClass("CheckA"))
        assertFalse(names.isTestClass("it_a"))
        assertTrue(names.isTestFunction("it_a"))
        assertFalse(names.isTestFunction("CheckA"))
    }

    @Test
    @Timeout(20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `many stars against a long name stay fast`() {
        val pattern = "*a".repeat(400) + "*b"
        val name = "a".repeat(5_000)

        assertFalse(PytestNames(emptyList(), emptyList(), listOf(pattern)).isTestFunction(name))
        assertFalse(files("*a*a*a*a*b").collects(Path.of("/s", "a".repeat(200) + ".py")))
        assertTrue(files("*a*a*a*a*b*").collects(Path.of("/s", "aaaab.py")))
    }
}
