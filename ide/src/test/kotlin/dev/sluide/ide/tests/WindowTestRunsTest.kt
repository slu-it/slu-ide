package dev.sluide.ide.tests

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.pythontests.PythonTests
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRuns
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowTestRunsTest {
    @Test
    fun `a source's side is the side of its tab, none without a tab`() {
        assertEquals(SourceSide.RIGHT, sourceSide(true))
        assertEquals(SourceSide.LEFT, sourceSide(false))
        assertEquals(null, sourceSide(null))
    }

    @Test
    fun `the Tests tab opens on the right unless the source is there`() {
        assertTrue(opensOnRight(null))
        assertTrue(opensOnRight(SourceSide.LEFT))
        assertFalse(opensOnRight(SourceSide.RIGHT))
    }

    @Test
    fun `all files are saved, even after one that fails, and the result says whether all worked`() {
        val a = Path.of("a.rs")
        val b = Path.of("b.rs")
        val c = Path.of("c.rs")
        val saved = ArrayList<Path>()

        val result =
            saveAll(listOf(a, b, c)) {
                saved.add(it)
                it != b
            }

        assertEquals(listOf(a, b, c), saved)
        assertFalse(result)
        assertTrue(saveAll(listOf(a, b)) { true })
        assertTrue(saveAll(emptyList()) { false })
    }

    @ParameterizedTest
    @CsvSource("lib.rs, RUST", "test_a.py, PYTHON", "a.test_it.PY, PYTHON")
    fun `a file's Run Tests is its language's`(
        name: String,
        language: String,
    ) {
        assertEquals(language, fileTestLanguage(Path.of(name)).name)
    }

    @ParameterizedTest
    @CsvSource(
        "false, false, '', 4",
        "true, false, Run Tests=RUST, 6",
        "false, true, Run Tests=PYTHON, 6",
        "true, true, Run Rust Tests=RUST|Run Python Tests=PYTHON, 8",
    )
    fun `a folder gets Run Tests where one language applies and one item each where both do`(
        rust: Boolean,
        python: Boolean,
        items: String,
        asked: Int,
    ) {
        var count = 0

        fun answer(applies: Boolean): () -> Boolean =
            {
                count++
                applies
            }

        val offered = FolderTestItem.entries.filter { it.offered(answer(rust), answer(python)) }

        assertEquals(items, offered.joinToString("|") { "${it.label}=${it.language}" })
        assertEquals(asked, count, "how often the languages are asked")
    }

    @Test
    fun `the window gives PythonTests its folder, the side of a file and the terminals`() {
        val tests = PythonTests(TestRuns(BackgroundTasks.forTests()))
        val folder = Path.of("project")
        val ran = ArrayList<List<Any>>()

        wirePythonTests(tests, { folder }, { SourceSide.LEFT }) { where, name, command ->
            ran += listOf(where, name, command)
        }
        tests.runInTerminal(folder, "Run a.py", "python3 a.py")

        assertEquals(folder, tests.projectFolder())
        assertEquals(SourceSide.LEFT, tests.sideOf(Path.of("a.py")))
        assertEquals(listOf<List<Any>>(listOf(folder, "Run a.py", "python3 a.py")), ran)
    }
}
