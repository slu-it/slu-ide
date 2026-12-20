package dev.sluide.rusttests.editor

import dev.sluide.rusttests.RustRunnable
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** The ▶ marks, the menu's runnable and the labels, over the recorded runnables (`runnables-files.jsonl`). */
class RunnableChoicesTest {
    /** lib.rs (L255): the crate root, `test-mod a` on `pub mod a;`, two doc tests, `mod tests` and its tests. */
    private val lib = runnables(254)

    private fun runnables(requestLine: Int) =
        assertNotNull(runnablesOf(runnablesAnswer("runnables-files", requestLine)))

    private fun named(
        name: String,
        requestLine: Int = 254,
    ): RustRunnable = runnables(requestLine).first { it.name == name }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            "tests::it_works | 254 | Run Test it_works",
            "main_test | 260 | Run Test main_test",
            "tests | 254 | Run Tests in Module tests",
            "a::tests | 256 | Run Tests in Module a::tests",
            "Thing::double | 254 | Run Doc Test Thing::double",
            "bench_add | 272 | Run Benchmark bench_add",
            "demo | 260 | Run demo",
        ],
    )
    fun `labels name the runnable as the menu and the tooltip show it`(
        name: String,
        requestLine: Int,
        label: String,
    ) {
        assertEquals(label, runLabel(named(name, requestLine)))
    }

    @ParameterizedTest(name = "line {0}")
    @CsvSource(
        // Inside it_works (29..33), inside `mod tests` (25..83), inside the crate root (0..84).
        "30, tests::it_works",
        // The attribute line of it_works and the doc comment above its name.
        "29, tests::it_works",
        // `#[cfg(test)]` above `mod tests`: in the module, before any test.
        "25, tests",
        // Between two tests.
        "34, tests",
        "1, a",
        "5, add_one",
    )
    fun `the menu offers the innermost runnable whose lines hold the line`(
        line: Int,
        name: String,
    ) {
        assertEquals(name, innermostAt(lib, line)?.name)
    }

    @Test
    fun `a line only the whole file holds offers no runnable`() {
        assertEquals(null, innermostAt(lib, 2))
        assertEquals(null, innermostAt(lib, 84))
        assertEquals(null, innermostAt(runnables(256), 3), "src/a.rs: line 3 lies in `test-mod a` only")
    }

    @Test
    fun `every runnable but the whole-file ones has its play mark on its name line`() {
        val marks = playMarks(lib)

        assertEquals(listOf(1, 3, 15, 26, 31, 36, 42, 46, 50, 56, 61, 67, 74, 80), marks.keys.sorted())
        assertEquals("tests::it_works", marks[31]?.name)
        assertEquals("Thing::double", marks[15]?.name)
        assertEquals(
            listOf(0, 5),
            playMarks(runnables(260)).keys.sorted(),
            "main.rs: main and main_test, no crate root",
        )
    }

    @Test
    fun `two runnables named on one line give one mark, the narrowest`() {
        // `fn main` (0..2) and `mod helper;` (0..0) of two recorded files, both named on line 0.
        val main = named("demo", 260)
        val helper = named("helper", 266)

        assertEquals(helper, playMarks(listOf(main, helper))[0])
        assertEquals(helper, playMarks(listOf(helper, main))[0])
        assertEquals(helper, innermostAt(listOf(main, helper), 0))
    }

    @Test
    fun `the narrowest runnable holding a line wins over a wider one that ends with it`() {
        // A module on lines 1..10 and its last test on lines 8..10: by width the test, by the last line neither.
        val module = named("tests").copy(nameLine = 1, lines = 1..10)
        val test = named("tests::it_works").copy(nameLine = 8, lines = 8..10)

        assertEquals(test, innermostAt(listOf(module, test), 9))
        assertEquals(test, innermostAt(listOf(test, module), 9))
    }

    @Test
    fun `the menu shows the runnable first, then Run Tests in File when the file lies in a package`() {
        val itWorks = named("tests::it_works")

        assertEquals(listOf(RunChoice.Runnable(itWorks), RunChoice.File), runChoices(lib, 30, fileApplies = true))
        assertEquals(listOf(RunChoice.Runnable(itWorks)), runChoices(lib, 30, fileApplies = false))
        assertEquals(listOf(RunChoice.File), runChoices(lib, 2, fileApplies = true), "outside any runnable")
        assertEquals(listOf(RunChoice.File), runChoices(emptyList(), 30, fileApplies = true), "before an answer")
        assertEquals(emptyList(), runChoices(emptyList(), 30, fileApplies = false))
    }
}
