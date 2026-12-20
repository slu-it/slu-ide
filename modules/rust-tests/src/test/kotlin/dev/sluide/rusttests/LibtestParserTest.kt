package dev.sluide.rusttests

import dev.sluide.testruns.TestEvent
import dev.sluide.testruns.TestEvent.BuildFailed
import dev.sluide.testruns.TestEvent.SuiteFinished
import dev.sluide.testruns.TestEvent.SuiteStarted
import dev.sluide.testruns.TestEvent.TestFinished
import dev.sluide.testruns.TestEvent.TestOutput
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestStatus
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class LibtestParserTest {
    private fun fixture(name: String): List<String> =
        requireNotNull(javaClass.getResource("/libtest/$name.txt")) { "no fixture $name" }
            .readText()
            .lines()

    private fun parse(
        fixture: String,
        spans: Boolean = false,
        crates: Map<String, String> = emptyMap(),
        exit: Int = 0,
    ): List<TestEvent> = parseLines(fixture(fixture), spans, crates, exit)

    private fun parseLines(
        lines: List<String>,
        spans: Boolean = false,
        crates: Map<String, String> = emptyMap(),
        exit: Int = 0,
    ): List<TestEvent> {
        val parser = LibtestParser(spans, crates)
        return lines.flatMap(parser::line) + parser.ended(exit)
    }

    private val lib = "demo/unittests src/lib.rs"

    @Test
    fun `a lib run reports its suite, every test with its status and the suite's end`() {
        val events = parse("lib-show-output", exit = 101)

        assertEquals(SuiteStarted(lib, "unittests src/lib.rs"), events.first())
        assertEquals(SuiteFinished(lib), events.last())
        val finished = events.filterIsInstance<TestFinished>()
        assertEquals(
            mapOf(
                "tests::ignored_plain" to TestStatus.IGNORED,
                "tests::ignored_slow" to TestStatus.IGNORED,
                "tests::async_works" to TestStatus.PASSED,
                "tests::fails" to TestStatus.FAILED,
                "a::tests::a_inner" to TestStatus.PASSED,
                "a::a_direct" to TestStatus.PASSED,
                "tests::it_works" to TestStatus.PASSED,
                "tests::panics" to TestStatus.PASSED,
                "tests::prints" to TestStatus.PASSED,
                "tests::panics_wrong" to TestStatus.FAILED,
                "tests::prints_and_fails" to TestStatus.FAILED,
                "tests::thread_panics" to TestStatus.FAILED,
                "a::b::tests::it_works" to TestStatus.PASSED,
            ),
            finished.associate { it.id.name to it.status },
        )
        assertEquals(13, finished.size)
        assertTrue(finished.all { it.id.suite == lib })
    }

    @Test
    fun `an ignore reason is the detail, an ignore without one has none`() {
        val finished = parse("lib-show-output").filterIsInstance<TestFinished>().associateBy { it.id.name }

        assertEquals("slow", finished.getValue("tests::ignored_slow").detail)
        assertEquals(null, finished.getValue("tests::ignored_plain").detail)
        assertEquals(null, finished.getValue("tests::fails").detail)
    }

    @Test
    fun `the captured blocks of successes and failures are the tests' output, the name lists are not`() {
        val outputs = parse("lib-show-output").filterIsInstance<TestOutput>().associate { it.id.name to it.text }

        assertEquals(
            setOf(
                "tests::panics",
                "tests::prints",
                "tests::fails",
                "tests::panics_wrong",
                "tests::prints_and_fails",
                "tests::thread_panics",
            ),
            outputs.keys,
        )
        assertEquals("to stdout\nto stderr", outputs.getValue("tests::prints"))
        assertEquals(
            "thread 'tests::panics' (10036) panicked at demo/src/lib.rs:52:9:\nboom",
            outputs.getValue("tests::panics"),
        )
        assertEquals(
            "thread 'tests::fails' (10034) panicked at demo/src/lib.rs:38:9:\n" +
                "assertion `left == right` failed: one plus one should be 3\n  left: 2\n right: 3\n" +
                "note: run with `RUST_BACKTRACE=1` environment variable to display a backtrace",
            outputs.getValue("tests::fails"),
        )
    }

    @Test
    fun `a block that the next header ends without a blank line keeps its last line`() {
        val outputs = parse("lib-show-output").filterIsInstance<TestOutput>().associate { it.id.name to it.text }

        assertTrue(outputs.getValue("tests::panics_wrong").endsWith(" expected substring: \"boom\""))
        assertEquals(
            "out before fail\nerr before fail\n\n" +
                "thread 'tests::prints_and_fails' (10039) panicked at demo/src/lib.rs:71:9:\nassertion failed: false",
            outputs.getValue("tests::prints_and_fails"),
        )
    }

    @Test
    fun `a panic of a spawned thread stays in the test's block`() {
        val text =
            parse("lib-show-output")
                .filterIsInstance<TestOutput>()
                .single { it.id.name == "tests::thread_panics" }
                .text

        assertTrue(text.contains("thread '<unnamed>' (10041) panicked at demo/src/lib.rs:76:39:\nin thread"))
        assertTrue(text.endsWith("called `Result::unwrap()` on an `Err` value: Any { .. }"))
    }

    @Test
    fun `a should panic test is named without the suffix`() {
        val names = parse("lib-show-output").filterIsInstance<TestFinished>().map { it.id.name }

        assertTrue("tests::panics" in names)
        assertTrue("tests::panics_wrong" in names)
        assertTrue(names.none { it.contains("should panic") })
    }

    @Test
    fun `a doc test that should panic is named without the suffix`() {
        val events = parseLines(listOf("   Doc-tests demo", "test demo/src/lib.rs - f (line 3) - should panic ... ok"))

        assertEquals(
            TestFinished(TestId("demo/Doc-tests demo", "demo/src/lib.rs - f (line 3)"), TestStatus.PASSED),
            events.filterIsInstance<TestFinished>().single(),
        )
    }

    @Test
    fun `the lines of a many-test run with long output each land in their own test's block`() {
        val events = parse("many-parallel", exit = 101)

        val finished = events.filterIsInstance<TestFinished>()
        val outputs = events.filterIsInstance<TestOutput>()
        assertEquals(60, finished.size)
        assertEquals(6, finished.count { it.status == TestStatus.FAILED })
        assertEquals(60, outputs.size)
        for (out in outputs) {
            val prints = out.text.lines().filter { "out line" in it || "err line" in it }
            assertEquals(40, prints.size, out.id.name)
            assertTrue(prints.all { it.startsWith(out.id.name + " ") }, out.id.name)
        }
    }

    @Test
    fun `a workspace run keeps the suites of two packages apart and prefixes their labels with the package`() {
        val crates = mapOf("demo" to "demo", "other" to "other")
        val started =
            parse("workspace-no-fail-fast", spans = true, crates = crates, exit = 101)
                .filterIsInstance<SuiteStarted>()

        assertEquals(
            listOf(
                SuiteStarted("demo/unittests src/lib.rs", "demo: unittests src/lib.rs"),
                SuiteStarted("demo/unittests src/main.rs", "demo: unittests src/main.rs"),
                SuiteStarted("demo/unittests src/bin/tool.rs", "demo: unittests src/bin/tool.rs"),
                SuiteStarted("demo/tests/api.rs", "demo: tests/api.rs"),
                SuiteStarted("demo/tests/sub/main.rs", "demo: tests/sub/main.rs"),
                SuiteStarted("other/unittests src/lib.rs", "other: unittests src/lib.rs"),
                SuiteStarted("demo/Doc-tests demo", "demo: Doc-tests demo"),
                SuiteStarted("other/Doc-tests other", "other: Doc-tests other"),
            ),
            started,
        )
    }

    @Test
    fun `a run of one package shows cargo's own label`() {
        val started = parse("integration-api").filterIsInstance<SuiteStarted>().single()

        assertEquals(SuiteStarted("demo/tests/api.rs", "tests/api.rs"), started)
    }

    @Test
    fun `integration tests are named without a crate prefix`() {
        val finished = parse("integration-all-quoted").filterIsInstance<TestFinished>()

        assertEquals(
            listOf(
                TestId("demo/tests/api.rs", "nested::api_nested"),
                TestId("demo/tests/api.rs", "api_works"),
                TestId("demo/tests/sub/main.rs", "helper::helper_test"),
                TestId("demo/tests/sub/main.rs", "sub_works"),
            ),
            finished.map { it.id },
        )
    }

    @Test
    fun `doc tests keep their names and take the package of their crate name`() {
        val events = parse("standalone-package", crates = mapOf("single_pkg" to "single-pkg"), exit = 101)

        assertTrue(SuiteStarted("single-pkg/Doc-tests single_pkg", "Doc-tests single_pkg") in events)
        assertEquals(
            TestFinished(TestId("single-pkg/Doc-tests single_pkg", "src/lib.rs - one (line 3)"), TestStatus.PASSED),
            events.filterIsInstance<TestFinished>().last(),
        )
    }

    @Test
    fun `doc test names with their file and line are kept as printed`() {
        val names = parse("doc").filterIsInstance<TestFinished>().map { it.id.name }

        assertEquals(listOf("demo/src/lib.rs - add_one (line 6)", "demo/src/lib.rs - Thing::double (line 18)"), names)
    }

    @Test
    fun `an executable in the deps folder gives its crate, mapped to its package`() {
        val line = "     Running unittests src/lib.rs (target/debug/deps/my_crate-0123456789abcdef)"

        val mapped = parseLines(listOf(line), crates = mapOf("my_crate" to "my-crate")).first()
        val unmapped = parseLines(listOf(line)).first()

        assertEquals(SuiteStarted("my-crate/unittests src/lib.rs", "unittests src/lib.rs"), mapped)
        assertEquals(SuiteStarted("my_crate/unittests src/lib.rs", "unittests src/lib.rs"), unmapped)
    }

    @Test
    fun `the last build folder of an executable path is the package's`() {
        val line =
            "     Running unittests src/lib.rs (/w/build/pkg/abc/out/t/debug/build/demo/c690dfa57eeedadf/out/demo-c69)"

        assertEquals(SuiteStarted(lib, "unittests src/lib.rs"), parseLines(listOf(line)).first())
    }

    @Test
    fun `an executable path of Windows or with an exe suffix gives its crate`() {
        val line = "     Running tests/api.rs (target\\debug\\deps\\api-0123456789abcdef.exe)"

        assertEquals(SuiteStarted("api/tests/api.rs", "tests/api.rs"), parseLines(listOf(line)).first())
    }

    @Test
    fun `an absolute executable path of the new layout gives its package`() {
        val line =
            "     Running unittests src/lib.rs (/w/target/debug/build/demo/c690dfa57eeedadf/out/demo-c690dfa57eeedadf)"

        assertEquals(SuiteStarted(lib, "unittests src/lib.rs"), parseLines(listOf(line)).first())
    }

    @Test
    fun `a name that is none of the layouts falls back to the executable's file name`() {
        val line = "     Running unittests src/lib.rs (/odd/place/thing)"

        assertEquals(
            SuiteStarted("thing/unittests src/lib.rs", "unittests src/lib.rs"),
            parseLines(listOf(line)).first(),
        )
    }

    @Test
    fun `a benchmark's result is a passed test with the bench text as its detail`() {
        val finished = parse("bench-nightly").filterIsInstance<TestFinished>().single()

        assertEquals(
            TestFinished(
                TestId("demo/benches/bb.rs", "bench_add"),
                TestStatus.PASSED,
                "bench: 0.42 ns/iter (+/- 0.10)",
            ),
            finished,
        )
    }

    @Test
    fun `a process that exits in a test ends its suite crashed, after the tests that reported`() {
        val events = parse("crash-exit", exit = 3)

        assertEquals(
            listOf(
                SuiteStarted("crash/unittests src/lib.rs", "unittests src/lib.rs"),
                TestFinished(TestId("crash/unittests src/lib.rs", "tests::before"), TestStatus.PASSED),
                SuiteFinished("crash/unittests src/lib.rs", crashed = true),
            ),
            events,
        )
    }

    @Test
    fun `an abort ends its suite crashed`() {
        val events = parse("crash-abort", exit = 101)

        assertEquals(
            listOf(
                SuiteStarted("crash/unittests src/lib.rs", "unittests src/lib.rs"),
                SuiteFinished("crash/unittests src/lib.rs", crashed = true),
            ),
            events,
        )
    }

    @Test
    fun `a suite without a result ends crashed when the next suite or doc tests start`() {
        val events =
            parseLines(
                listOf(
                    "     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)",
                    "running 1 test",
                    "     Running tests/x.rs (target/debug/build/a/h2/out/x-h2)",
                    "running 1 test",
                    "   Doc-tests a",
                ),
            )

        assertEquals(
            listOf(
                SuiteStarted("a/unittests src/lib.rs", "unittests src/lib.rs"),
                SuiteFinished("a/unittests src/lib.rs", crashed = true),
                SuiteStarted("a/tests/x.rs", "tests/x.rs"),
                SuiteFinished("a/tests/x.rs", crashed = true),
                SuiteStarted("a/Doc-tests a", "Doc-tests a"),
                SuiteFinished("a/Doc-tests a", crashed = true),
            ),
            events,
        )
    }

    @Test
    fun `an open block of a crashed suite is output before the suite's end`() {
        val events =
            parseLines(
                listOf(
                    "     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)",
                    "---- t stdout ----",
                    "half",
                ),
            )

        assertEquals(
            listOf(
                SuiteStarted("a/unittests src/lib.rs", "unittests src/lib.rs"),
                TestOutput(TestId("a/unittests src/lib.rs", "t"), "half"),
                SuiteFinished("a/unittests src/lib.rs", crashed = true),
            ),
            events,
        )
    }

    @Test
    fun `a compile error is a build failure with cargo's summary line, once`() {
        val events = parse("compile-error", exit = 101)

        assertEquals(
            listOf(BuildFailed("error: could not compile `broken` (lib) due to 1 previous error")),
            events,
        )
    }

    @Test
    fun `the build failure comes at the line that summarizes it, not at the end`() {
        val parser = LibtestParser(false)
        val lines = fixture("compile-error")
        val at = lines.indexOfFirst { it.startsWith("error: could not compile") }

        assertTrue(lines.take(at).all { parser.line(it).isEmpty() })
        assertEquals(1, parser.line(lines[at]).size)
    }

    @Test
    fun `a benchmark that cannot compile on stable fails the build`() {
        val events = parse("bench-stable", exit = 101)

        assertEquals(
            listOf(BuildFailed("error: could not compile `demo` (bench \"bb\") due to 1 previous error")),
            events,
        )
    }

    @Test
    fun `an error before any suite that does not say could not compile fails the build when the process ends`() {
        val parser = LibtestParser(false)
        val lines = listOf("error: no bin target named `x` in default-run packages", "help: available")

        assertTrue(lines.flatMap(parser::line).isEmpty())
        assertEquals(
            listOf(BuildFailed("error: no bin target named `x` in default-run packages")),
            parser.ended(101),
        )
    }

    @Test
    fun `an error before any suite is no build failure when the process ended well`() {
        val parser = LibtestParser(false)
        parser.line("error: something")

        assertEquals(emptyList(), parser.ended(0))
    }

    @Test
    fun `an error line after a suite started is no build failure`() {
        val parser = LibtestParser(false)
        parser.line("     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)")
        parser.line("error: test failed, to rerun pass `-p a --lib`")

        assertEquals(listOf(SuiteFinished("a/unittests src/lib.rs", crashed = true)), parser.ended(101))
    }

    @Test
    fun `a could not compile after a suite started is no build failure either`() {
        val parser = LibtestParser(false)
        parser.line("     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)")

        assertEquals(emptyList(), parser.line("error: could not compile `a` (lib test) due to 1 previous error"))
    }

    @Test
    fun `a build failure is reported once even if the process ends with an error line`() {
        val parser = LibtestParser(false)
        val first = parser.line("error: could not compile `a` (lib) due to 1 previous error")
        parser.line("error: could not compile `a` (lib test) due to 1 previous error")

        assertEquals(1, first.size)
        assertEquals(emptyList(), parser.ended(101))
    }

    @Test
    fun `the first error before any suite is the one reported, whatever lines come before it`() {
        val parser = LibtestParser(false)
        listOf("   Compiling x v0.1.0", "error: first", "error: second").forEach { parser.line(it) }

        assertEquals(listOf(BuildFailed("error: first")), parser.ended(101))
    }

    @Test
    fun `an error line before a suite that then ran is no build failure at the end`() {
        val parser = LibtestParser(false)
        parser.line("error: early")
        parser.line("     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)")
        parser.line("test result: FAILED. 0 passed;")

        assertEquals(emptyList(), parser.ended(101))
    }

    @Test
    fun `a failed process with no output at all is no build failure`() {
        assertEquals(emptyList(), LibtestParser(false).ended(101))
    }

    @Test
    fun `a could not compile between the suites is no build failure`() {
        val parser = LibtestParser(false)
        parser.line("     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)")
        parser.line("test result: ok. 0 passed;")

        assertEquals(emptyList(), parser.line("error: could not compile `a` (doc test) due to 1 previous error"))
        assertEquals(emptyList(), parser.ended(101))
    }

    @Test
    fun `a test that runs over a minute gives no event for the warning`() {
        val parser = LibtestParser(false)
        parser.line("     Running unittests src/lib.rs (target/debug/build/slow/h/out/slow-h)")

        assertEquals(emptyList(), parser.line("test sleeps_long has been running for over 60 seconds"))
    }

    @Test
    fun `the slow fixture ends with both of its suites finished`() {
        val events = parse("slow-over-60s")

        assertEquals(
            listOf(
                SuiteStarted("slow/unittests src/lib.rs", "unittests src/lib.rs"),
                TestFinished(TestId("slow/unittests src/lib.rs", "quick"), TestStatus.PASSED),
                TestFinished(TestId("slow/unittests src/lib.rs", "sleeps_long"), TestStatus.PASSED),
                TestOutput(TestId("slow/unittests src/lib.rs", "sleeps_long"), "sleeping 65"),
                SuiteFinished("slow/unittests src/lib.rs"),
                SuiteStarted("slow/Doc-tests slow", "Doc-tests slow"),
                SuiteFinished("slow/Doc-tests slow"),
            ),
            events,
        )
    }

    private val head = "     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)"
    private val key = "a/unittests src/lib.rs"

    @Test
    fun `a line in a block that looks like a result is output, not a result`() {
        val events =
            parseLines(
                listOf(
                    head,
                    "---- t stdout ----",
                    "test fake ... ok",
                    "test result: nonsense",
                    "",
                    "successes:",
                    "    t",
                    "",
                    "test result: ok. 1 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out; finished in 0.00s",
                ),
            )

        assertEquals(emptyList(), events.filterIsInstance<TestFinished>())
        assertEquals(
            listOf(
                SuiteStarted(key, "unittests src/lib.rs"),
                TestOutput(TestId(key, "t"), "test fake ... ok\ntest result: nonsense"),
                SuiteFinished(key),
            ),
            events,
        )
    }

    @Test
    fun `lines of a block that look like a suite start do not end the suite or start another`() {
        val captured =
            listOf(
                "     Running migration (dry run)",
                "   Doc-tests everything",
                "Running migration (dry run)",
                "successes:",
                "failures:",
            )
        val events =
            parseLines(
                listOf(head, "---- t stdout ----") + captured +
                    listOf("", "successes:", "    t", "", "test result: ok. 1 passed; 0 failed;"),
            )

        assertEquals(
            listOf(
                SuiteStarted(key, "unittests src/lib.rs"),
                TestOutput(TestId(key, "t"), captured.joinToString("\n")),
                SuiteFinished(key),
            ),
            events,
        )
    }

    @Test
    fun `a line that is not in cargo's status column is no suite start even outside a block`() {
        val events = parseLines(listOf("Running migration (dry run)", "Doc-tests everything", " Running x (y)"))

        assertEquals(emptyList(), events)
    }

    @Test
    fun `a block header inside a block is the next test's header, even right after a line`() {
        val events = parseLines(listOf(head, "---- a stdout ----", "text", "---- b stdout ----", "more"))

        assertEquals(
            listOf(TestId(key, "a") to "text", TestId(key, "b") to "more"),
            events.filterIsInstance<TestOutput>().map { it.id to it.text },
        )
    }

    @Test
    fun `an output block longer than the limit is cut with a marker`() {
        val parser = LibtestParser(false, maxBlockChars = 20)
        val lines = listOf(head, "---- t stdout ----", "0123456789", "abcdefghij", "klmnopqrst", "uvwxyz", "")
        val events = lines.flatMap(parser::line) + parser.line("test result: ok. 1 passed;")

        assertEquals(
            "0123456789\n[output cut: more than 20 characters]",
            events.filterIsInstance<TestOutput>().single().text,
        )
    }

    @Test
    fun `a block of exactly the limit is not cut`() {
        val parser = LibtestParser(false, maxBlockChars = 22)
        val lines = listOf(head, "---- t stdout ----", "0123456789", "abcdefghij")
        val events = lines.flatMap(parser::line) + parser.ended(0)

        assertEquals("0123456789\nabcdefghij", events.filterIsInstance<TestOutput>().single().text)
    }

    @Test
    fun `the names of padded benchmarks are trimmed`() {
        val finished = parse("bench-padded").filterIsInstance<TestFinished>().filter { it.detail != null }

        assertEquals(
            listOf(
                TestFinished(TestId("pad/benches/bb.rs", "b_a"), TestStatus.PASSED, "bench: 0.22 ns/iter (+/- 0.01)"),
                TestFinished(
                    TestId("pad/benches/bb.rs", "b_much_longer_name"),
                    TestStatus.PASSED,
                    "bench: 0.23 ns/iter (+/- 0.02)",
                ),
            ),
            finished,
        )
    }

    @Test
    fun `benchmarks run by cargo test are plain passed tests`() {
        val finished = parse("test-bench-padded").filterIsInstance<TestFinished>()

        assertEquals(setOf("b_a", "b_much_longer_name"), finished.map { it.id.name }.toSet())
        assertTrue(finished.all { it.status == TestStatus.PASSED && it.detail == null })
    }

    @Test
    fun `doc tests lose the compile and compile fail mode suffixes, and their output keeps their name`() {
        val events = parse("doc-modes")

        assertEquals(
            listOf("src/lib.rs - a (line 3)", "src/lib.rs - b (line 10)", "src/lib.rs - c (line 17)"),
            events.filterIsInstance<TestFinished>().map { it.id.name },
        )
        assertEquals(
            listOf("src/lib.rs - b (line 10)"),
            events.filterIsInstance<TestOutput>().map { it.id.name },
        )
    }

    @Test
    fun `a name is trimmed at its end only`() {
        val parser = LibtestParser(false)
        parser.line(head)

        val events = parser.line("test  odd name   ... ok")

        assertEquals(TestId(key, " odd name"), (events.single() as TestFinished).id)
    }

    @Test
    fun `a name that contains the separator is split at the last one`() {
        val parser = LibtestParser(false)
        parser.line("     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)")

        val events = parser.line("test weird ... name ... ok")

        assertEquals(
            listOf(TestFinished(TestId("a/unittests src/lib.rs", "weird ... name"), TestStatus.PASSED)),
            events,
        )
    }

    @Test
    fun `hostile lines give no events and no exception`() {
        val parser = LibtestParser(true)
        val hostile =
            listOf(
                "",
                " ",
                "test",
                "test ",
                "test  ... ok",
                "test x ...",
                "test x ... maybe",
                "running",
                "---- x stdout ----",
                "---- stdout ----",
                "failures:",
                "successes:",
                "    orphan",
                "test result: ok.",
                "Running",
                "     Running (x)",
                "   Doc-tests",
            )

        assertEquals(emptyList(), hostile.flatMap(parser::line))
        assertEquals(emptyList(), parser.ended(0))
    }

    @Test
    fun `a result line before any suite gives no event`() {
        assertEquals(emptyList(), LibtestParser(false).line("test x ... ok"))
    }

    @Test
    fun `output for a test that never reported is output of that test`() {
        val parser = LibtestParser(false)
        parser.line("     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)")
        parser.line("---- ghost stdout ----")
        parser.line("boo")

        assertEquals(
            listOf(TestOutput(TestId("a/unittests src/lib.rs", "ghost"), "boo")),
            parser.line("test result: ok. 0 passed;").filterIsInstance<TestOutput>(),
        )
    }

    @Test
    fun `an empty block gives no output`() {
        val parser = LibtestParser(false)
        parser.line("     Running unittests src/lib.rs (target/debug/build/a/h/out/a-h)")
        parser.line("---- quiet stdout ----")
        parser.line("")

        assertEquals(
            listOf(SuiteFinished("a/unittests src/lib.rs")),
            parser.line("test result: ok. 0 passed;"),
        )
    }

    @ParameterizedTest
    @MethodSource("fixtures")
    fun `every fixture parses without an exception, with each started suite finished once`(name: String) {
        val events = parse(name, spans = true, exit = 1)

        val started = events.filterIsInstance<SuiteStarted>().map { it.suite }
        val finished = events.filterIsInstance<SuiteFinished>().map { it.suite }
        assertEquals(started, finished)
    }

    companion object {
        @JvmStatic
        fun fixtures(): List<String> =
            File(LibtestParserTest::class.java.getResource("/libtest/lib-show-output.txt")!!.toURI())
                .parentFile
                .listFiles { f -> f.name.endsWith(".txt") }!!
                .map { it.name.removeSuffix(".txt") }
                .sorted()
    }
}
