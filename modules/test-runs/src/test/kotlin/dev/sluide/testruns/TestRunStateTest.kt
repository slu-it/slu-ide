package dev.sluide.testruns

import dev.sluide.testruns.TestEvent.BuildFailed
import dev.sluide.testruns.TestEvent.SuiteFinished
import dev.sluide.testruns.TestEvent.SuiteStarted
import dev.sluide.testruns.TestEvent.TestFinished
import dev.sluide.testruns.TestEvent.TestOutput
import dev.sluide.testruns.TestEvent.TestStarted
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal class TestRunStateTest {
    private var now = 1_000_000_000L
    private val state = TestRunState("cargo test", { now }).apply { started() }

    private fun id(name: String) = TestId("lib", name)

    private fun events(vararg events: TestEvent) = state.update(emptyList(), events.toList())

    /** The labels of the tree below [nodes], a node's children indented under it. */
    private fun tree(
        nodes: List<TestNode> = state.suites,
        indent: String = "",
    ): List<String> =
        nodes.flatMap {
            listOf("$indent${it.kind} ${it.label} ${it.status.get()}") +
                tree(it.children, "$indent  ")
        }

    @Test
    fun `a started suite shows its label and runs`() {
        events(SuiteStarted("lib", "unittests src/lib.rs"))

        assertEquals(listOf("SUITE unittests src/lib.rs RUNNING"), tree())
        assertEquals(TestRunStatus.Running, state.status.get())
        assertEquals("lib", state.suite("lib")?.suite)
    }

    @Test
    fun `test names are split into modules at double colons, and a module and a test may share a name`() {
        events(
            SuiteStarted("lib", "unittests src/lib.rs"),
            TestFinished(id("a::b::it_works"), TestStatus.PASSED),
            TestFinished(id("a::b"), TestStatus.PASSED),
            TestFinished(id("a::other"), TestStatus.PASSED),
            TestFinished(id("top"), TestStatus.PASSED),
        )

        assertEquals(
            listOf(
                "SUITE unittests src/lib.rs RUNNING",
                "  MODULE a PASSED",
                "    MODULE b PASSED",
                "      TEST it_works PASSED",
                "    TEST b PASSED",
                "    TEST other PASSED",
                "  TEST top PASSED",
            ),
            tree(),
        )
        val test = state.test(id("a::b::it_works"))
        assertEquals(id("a::b::it_works"), test?.id)
        assertEquals("lib", test?.suite)
        assertEquals(TestNodeKind.MODULE, test?.parent?.kind)
    }

    @Test
    fun `modules come before tests at each level, each in the order they were reported`() {
        events(
            TestFinished(id("top"), TestStatus.PASSED),
            TestFinished(id("z::t"), TestStatus.PASSED),
            TestFinished(id("first"), TestStatus.PASSED),
            TestFinished(id("y::s"), TestStatus.PASSED),
            TestFinished(id("y::x::r"), TestStatus.PASSED),
            TestFinished(id("y::w::q"), TestStatus.PASSED),
        )

        assertEquals(
            listOf("MODULE z", "MODULE y", "TEST top", "TEST first"),
            state.suites
                .single()
                .children
                .map { "${it.kind} ${it.label}" },
        )
        assertEquals(
            listOf("MODULE x", "MODULE w", "TEST s"),
            state
                .test(id("y::s"))
                ?.parent
                ?.children
                ?.map { "${it.kind} ${it.label}" },
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["demo/src/lib.rs - Foo::bar (line 6)", "::x", "a::", "a::::b"])
    fun `names with a space or an empty part stay whole`(name: String) {
        events(SuiteStarted("lib", "lib"), TestFinished(id(name), TestStatus.PASSED))

        assertEquals(listOf("SUITE lib RUNNING", "  TEST $name PASSED"), tree())
    }

    @Test
    fun `a module fails with a failed test, passes with a passed and an ignored one, else is ignored`() {
        events(
            SuiteStarted("lib", "lib"),
            TestFinished(id("f::ok"), TestStatus.PASSED),
            TestFinished(id("f::bad"), TestStatus.FAILED),
            TestFinished(id("f::skip"), TestStatus.IGNORED),
            TestFinished(id("p::ok"), TestStatus.PASSED),
            TestFinished(id("p::skip"), TestStatus.IGNORED),
            TestFinished(id("i::skip"), TestStatus.IGNORED),
            SuiteFinished("lib"),
        )

        assertEquals(
            listOf("SUITE lib FAILED", "MODULE f FAILED", "MODULE p PASSED", "MODULE i IGNORED"),
            tree().filter { !it.startsWith("    ") }.map { it.trim() },
        )
    }

    @Test
    fun `a finished suite without failures passes, and one without tests too`() {
        events(
            SuiteStarted("lib", "lib"),
            TestFinished(id("ok"), TestStatus.PASSED),
            TestFinished(id("skip"), TestStatus.IGNORED),
            SuiteFinished("lib"),
            SuiteStarted("empty", "Doc-tests demo"),
            SuiteFinished("empty"),
        )

        assertEquals(listOf(TestNodeStatus.PASSED, TestNodeStatus.PASSED), state.suites.map { it.status.get() })
    }

    @Test
    fun `a crashed suite shows so and fails a run that exited with 0 without a failed test`() {
        events(
            SuiteStarted("lib", "lib"),
            TestFinished(id("ok"), TestStatus.PASSED),
            SuiteFinished("lib", crashed = true),
        )
        state.ended(0, stopped = false)

        assertEquals(TestNodeStatus.CRASHED, state.suite("lib")?.status?.get())
        assertEquals(TestRunStatus.Failed(0), state.status.get())
    }

    @Test
    fun `a suite that only finished is named by its key`() {
        events(SuiteFinished("other"))

        assertEquals(listOf("SUITE other PASSED"), tree())
    }

    @Test
    fun `a suite that finishes after a crashed one leaves the run failed`() {
        events(
            SuiteStarted("lib", "lib"),
            SuiteFinished("lib", crashed = true),
            SuiteStarted("api", "api"),
            TestFinished(TestId("api", "t"), TestStatus.PASSED),
            SuiteFinished("api"),
        )

        state.ended(0, stopped = false)

        assertEquals(TestRunStatus.Failed(0), state.status.get())
    }

    @Test
    fun `the real clock counts the time of a run`() {
        val timed = TestRunState("x").apply { started() }
        val first = timed.elapsed()
        val start = System.nanoTime()
        // Spins for a millisecond: no signal tells that the clock moved on.
        while (System.nanoTime() - start < 1_000_000) Thread.onSpinWait()

        assertTrue(timed.elapsed() - first >= 1.milliseconds, "${timed.elapsed()} after $first")
    }

    @Test
    fun `a test of a suite that never started gets a suite named by its key`() {
        events(TestFinished(TestId("other", "t"), TestStatus.PASSED))

        assertEquals(listOf("SUITE other RUNNING", "  TEST t PASSED"), tree())
    }

    @Test
    fun `a suite started twice keeps one node`() {
        events(SuiteStarted("lib", "first"), SuiteStarted("lib", "second"), TestFinished(id("t"), TestStatus.PASSED))

        assertEquals(listOf("SUITE first RUNNING", "  TEST t PASSED"), tree())
    }

    @Test
    fun `output after and before the result belongs to the test, joined by line breaks`() {
        events(
            SuiteStarted("lib", "lib"),
            TestOutput(id("early"), "before"),
            TestFinished(id("late"), TestStatus.FAILED),
            TestFinished(id("early"), TestStatus.PASSED),
        )
        events(TestOutput(id("late"), "thread panicked\nat src/lib.rs:3:5"), TestOutput(id("late"), "more"))

        assertEquals("thread panicked\nat src/lib.rs:3:5\nmore", state.test(id("late"))?.output?.get())
        assertEquals("thread panicked\nat src/lib.rs:3:5\nmore", state.outputOf(id("late")))
        assertEquals("before", state.test(id("early"))?.output?.get())
        assertEquals("", state.outputOf(id("none")))
    }

    @Test
    fun `output of a test that never ended is kept without a node`() {
        events(SuiteStarted("lib", "lib"), TestOutput(id("never"), "printed"))

        assertNull(state.test(id("never")))
        assertEquals("printed", state.outputOf(id("never")))
    }

    @Test
    fun `output that came in an earlier batch shows once its test ends`() {
        events(SuiteStarted("lib", "lib"), TestOutput(id("t"), "early"))

        events(TestFinished(id("t"), TestStatus.PASSED))

        assertEquals("early", state.test(id("t"))?.output?.get())
    }

    @Test
    fun `a test's output and the counts change once per batch`() {
        events(SuiteStarted("lib", "lib"), TestFinished(id("t"), TestStatus.PASSED))
        val node = checkNotNull(state.test(id("t")))
        val outputs = mutableListOf<String>()
        node.output.addListener { _, _, value -> outputs += value }
        val counts = mutableListOf<Number>()
        state.passed.addListener { _, _, value -> counts += value }

        events(
            TestOutput(id("t"), "one"),
            TestOutput(id("t"), "two"),
            TestFinished(id("u"), TestStatus.PASSED),
            TestFinished(id("v"), TestStatus.PASSED),
        )

        assertEquals(listOf("one\ntwo"), outputs)
        assertEquals(listOf<Number>(3), counts)
    }

    @Test
    fun `counts, details and failed tests in their order`() {
        events(
            SuiteStarted("lib", "lib"),
            TestFinished(id("b"), TestStatus.FAILED),
            TestFinished(id("ok"), TestStatus.PASSED),
            TestFinished(id("skip"), TestStatus.IGNORED, "needs a database"),
            TestFinished(TestId("api", "a"), TestStatus.FAILED),
            TestFinished(id("bench"), TestStatus.PASSED, "bench: 12 ns/iter (+/- 1)"),
        )

        assertEquals(listOf(2, 2, 1), listOf(state.passed.get(), state.failed.get(), state.ignored.get()))
        assertEquals("needs a database", state.test(id("skip"))?.detail?.get())
        assertEquals("bench: 12 ns/iter (+/- 1)", state.test(id("bench"))?.detail?.get())
        assertNull(state.test(id("ok"))?.detail?.get())
        assertEquals(
            listOf(TestNodeStatus.FAILED, TestNodeStatus.PASSED, TestNodeStatus.IGNORED),
            listOf("b", "ok", "skip").map { state.test(id(it))?.status?.get() },
        )
        assertEquals(listOf(id("b"), TestId("api", "a")), state.failedTests())
    }

    @Test
    fun `a test reported twice keeps one node and counts with its last result`() {
        events(SuiteStarted("lib", "lib"), TestFinished(id("t"), TestStatus.FAILED))
        val node = state.test(id("t"))

        events(TestFinished(id("t"), TestStatus.PASSED, "again"))

        assertSame(node, state.test(id("t")))
        assertEquals(listOf("SUITE lib RUNNING", "  TEST t PASSED"), tree())
        assertEquals(listOf(1, 0), listOf(state.passed.get(), state.failed.get()))
        assertEquals("again", node?.detail?.get())
        assertEquals(emptyList(), state.failedTests())
    }

    @Test
    fun `a module turns from failed to passed when its failed test is reported again as passed`() {
        events(
            SuiteStarted("lib", "lib"),
            TestFinished(id("m::t"), TestStatus.FAILED),
            TestFinished(id("m::t"), TestStatus.PASSED),
        )

        assertEquals(
            TestNodeStatus.PASSED,
            state
                .suite("lib")
                ?.children
                ?.single()
                ?.status
                ?.get(),
        )
    }

    /** Passed, failed and ignored tests so far. */
    private fun counts() = listOf(state.passed.get(), state.failed.get(), state.ignored.get())

    @Test
    fun `a started test runs uncounted until its result comes, on the same node`() {
        events(SuiteStarted("lib", "lib"), TestStarted(id("m::t")))

        assertEquals(listOf("SUITE lib RUNNING", "  MODULE m RUNNING", "    TEST t RUNNING"), tree())
        assertEquals(listOf(0, 0, 0), counts())
        val node = state.test(id("m::t"))

        events(TestFinished(id("m::t"), TestStatus.PASSED))

        assertEquals(listOf("SUITE lib RUNNING", "  MODULE m PASSED", "    TEST t PASSED"), tree())
        assertEquals(listOf(1, 0, 0), counts())
        assertSame(node, state.test(id("m::t")))
    }

    @Test
    fun `a running test started again changes nothing, so one result ends it`() {
        events(TestStarted(id("m::t")), TestStarted(id("m::t")))
        assertEquals(listOf("SUITE lib RUNNING", "  MODULE m RUNNING", "    TEST t RUNNING"), tree())

        events(TestFinished(id("m::t"), TestStatus.PASSED))

        assertEquals(listOf("SUITE lib RUNNING", "  MODULE m PASSED", "    TEST t PASSED"), tree())
    }

    @ParameterizedTest
    @CsvSource("PASSED, '1,0,0'", "FAILED, '0,1,0'", "IGNORED, '0,0,1'")
    fun `an ended test that starts again loses its result and its detail until it ends again`(
        status: TestStatus,
        before: String,
    ) {
        events(TestFinished(id("m::t"), status, "detail"))
        assertEquals(before, counts().joinToString(","))

        events(TestStarted(id("m::t")))

        assertEquals(listOf(0, 0, 0), counts())
        assertEquals(emptyList(), state.failedTests())
        assertEquals(listOf("SUITE lib RUNNING", "  MODULE m RUNNING", "    TEST t RUNNING"), tree())
        assertNull(state.test(id("m::t"))?.detail?.get())

        events(TestFinished(id("m::t"), TestStatus.PASSED))

        assertEquals(listOf(1, 0, 0), counts())
        assertEquals(listOf("SUITE lib RUNNING", "  MODULE m PASSED", "    TEST t PASSED"), tree())
    }

    @Test
    fun `a given path is the test's place, its parts taken whole, beside a test named like a group`() {
        events(
            SuiteStarted("lib", "lib"),
            TestStarted(id("test_a[1::2]"), listOf("TestCart", "test_a", "[1::2]")),
            TestFinished(id("test_a[x y]"), TestStatus.PASSED, path = listOf("TestCart", "test_a", "[x y]")),
            TestFinished(id("test_a"), TestStatus.PASSED, path = listOf("TestCart", "test_a")),
        )

        assertEquals(
            listOf(
                "SUITE lib RUNNING",
                "  MODULE TestCart RUNNING",
                "    MODULE test_a RUNNING",
                "      TEST [1::2] RUNNING",
                "      TEST [x y] PASSED",
                "    TEST test_a PASSED",
            ),
            tree(),
        )
    }

    @Test
    fun `two tests at the same path get a row each`() {
        val path = listOf("test_a", "[…]")
        events(
            TestFinished(id("test_a[1]"), TestStatus.PASSED, path = path),
            TestFinished(id("test_a[2]"), TestStatus.FAILED, path = path),
        )

        assertEquals(
            listOf("SUITE lib RUNNING", "  MODULE test_a FAILED", "    TEST […] PASSED", "    TEST […] FAILED"),
            tree(),
        )
    }

    @Test
    fun `a test keeps the place it was first reported at`() {
        events(
            TestStarted(id("a::t"), listOf("first", "t")),
            TestFinished(id("a::t"), TestStatus.PASSED, path = listOf("second", "t")),
        )

        assertEquals(listOf("SUITE lib RUNNING", "  MODULE first PASSED", "    TEST t PASSED"), tree())
    }

    @Test
    fun `an empty path is none`() {
        events(TestFinished(id("a::t"), TestStatus.PASSED, path = emptyList()))

        assertEquals(listOf("SUITE lib RUNNING", "  MODULE a PASSED", "    TEST t PASSED"), tree())
    }

    @Test
    fun `a test's duration is its last result's, none while it runs again or for a group`() {
        events(TestFinished(id("m::t"), TestStatus.FAILED, duration = 420.milliseconds))
        val duration = checkNotNull(state.test(id("m::t"))).duration
        assertEquals(420.milliseconds, duration.get())
        assertNull(
            state
                .test(id("m::t"))
                ?.parent
                ?.duration
                ?.get(),
        )

        events(TestStarted(id("m::t")))
        assertNull(duration.get())

        events(TestFinished(id("m::t"), TestStatus.PASSED, duration = 2.seconds))
        assertEquals(2.seconds, duration.get())
    }

    @Test
    fun `output of a running test shows on its node`() {
        events(TestStarted(id("t")))

        events(TestOutput(id("t"), "so far"))

        assertEquals("so far", state.test(id("t"))?.output?.get())
    }

    @Test
    fun `a module with a failed test failed though another runs, and else runs while one does`() {
        events(
            TestFinished(id("f::bad"), TestStatus.FAILED),
            TestStarted(id("f::slow")),
            TestFinished(id("r::ok"), TestStatus.PASSED),
            TestStarted(id("r::deep::slow")),
        )

        assertEquals(
            listOf("MODULE f FAILED", "MODULE r RUNNING", "MODULE deep RUNNING"),
            tree().map { it.trim() }.filter { it.startsWith("MODULE") },
        )

        events(TestStarted(id("r::other")), TestFinished(id("r::deep::slow"), TestStatus.PASSED))

        assertEquals(
            listOf("MODULE f FAILED", "MODULE r RUNNING", "MODULE deep PASSED"),
            tree().map { it.trim() }.filter { it.startsWith("MODULE") },
        )
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 139])
    fun `tests still running when the process ends crashed and fail the run, whatever the exit code`(exitCode: Int) {
        events(
            SuiteStarted("lib", "lib"),
            TestFinished(id("ok"), TestStatus.PASSED),
            TestStarted(id("z::boom")),
            TestStarted(id("a")),
        )

        state.ended(exitCode, stopped = false)

        assertEquals(
            listOf(
                "SUITE lib FAILED",
                "  MODULE z FAILED",
                "    TEST boom CRASHED",
                "  TEST ok PASSED",
                "  TEST a CRASHED",
            ),
            tree(),
        )
        assertEquals("crashed", state.test(id("a"))?.detail?.get())
        assertNull(state.test(id("ok"))?.detail?.get())
        assertEquals(listOf(1, 2, 0), counts())
        assertEquals(listOf(id("z::boom"), id("a")), state.failedTests())
        assertEquals(TestRunStatus.Failed(exitCode), state.status.get())
    }

    @Test
    fun `tests still running when the run was stopped are stopped, uncounted and not to be rerun as failed`() {
        events(
            SuiteStarted("lib", "lib"),
            TestFinished(id("m::ok"), TestStatus.PASSED),
            TestStarted(id("m::slow")),
        )

        state.ended(143, stopped = true)

        assertEquals(
            listOf("SUITE lib STOPPED", "  MODULE m STOPPED", "    TEST ok PASSED", "    TEST slow STOPPED"),
            tree(),
        )
        assertNull(state.test(id("m::slow"))?.detail?.get())
        assertEquals(listOf(1, 0, 0), counts())
        assertEquals(emptyList(), state.failedTests())
        assertEquals(TestRunStatus.Stopped, state.status.get())
    }

    @Test
    fun `exit code 0 without a failed test passes`() {
        events(SuiteStarted("lib", "lib"), TestFinished(id("t"), TestStatus.PASSED), SuiteFinished("lib"))

        state.ended(0, stopped = false)

        assertEquals(TestRunStatus.Passed, state.status.get())
    }

    @Test
    fun `a failed test fails the run even with exit code 0`() {
        events(SuiteStarted("lib", "lib"), TestFinished(id("t"), TestStatus.FAILED), SuiteFinished("lib"))

        state.ended(0, stopped = false)

        assertEquals(TestRunStatus.Failed(0), state.status.get())
    }

    @Test
    fun `an exit code other than 0 fails the run without a failed test`() {
        state.ended(101, stopped = false)

        assertEquals(TestRunStatus.Failed(101), state.status.get())
    }

    @Test
    fun `a failed build says the first failure's message`() {
        events(BuildFailed("could not compile `demo`"), BuildFailed("could not compile `other`"))

        state.ended(101, stopped = false)

        assertEquals(TestRunStatus.BuildFailed("could not compile `demo`"), state.status.get())
    }

    @Test
    fun `a failed build carries the first failure's headline`() {
        events(BuildFailed("test_a.py", "Collection failed"), BuildFailed("test_b.py", "Other"))

        state.ended(2, stopped = false)

        assertEquals(TestRunStatus.BuildFailed("test_a.py", "Collection failed"), state.status.get())
    }

    @Test
    fun `a stopped run is stopped whatever its exit code, failures and build`() {
        events(SuiteStarted("lib", "lib"), TestFinished(id("t"), TestStatus.FAILED), BuildFailed("could not compile"))

        state.ended(0, stopped = true)

        assertEquals(TestRunStatus.Stopped, state.status.get())
    }

    @Test
    fun `a suite still running at the end is stopped when the run was, else shows its tests`() {
        val stopped = TestRunState("x").apply { started() }
        stopped.update(emptyList(), listOf(SuiteStarted("lib", "lib"), TestFinished(id("t"), TestStatus.FAILED)))
        events(SuiteStarted("lib", "lib"), TestFinished(id("t"), TestStatus.FAILED), SuiteStarted("api", "api"))

        stopped.ended(143, stopped = true)
        state.ended(101, stopped = false)

        assertEquals(TestNodeStatus.STOPPED, stopped.suite("lib")?.status?.get())
        assertEquals(listOf(TestNodeStatus.FAILED, TestNodeStatus.PASSED), state.suites.map { it.status.get() })
    }

    @Test
    fun `a finished suite keeps its status when the run is stopped`() {
        events(SuiteStarted("lib", "lib"), TestFinished(id("t"), TestStatus.FAILED), SuiteFinished("lib"))

        state.ended(143, stopped = true)

        assertEquals(TestNodeStatus.FAILED, state.suite("lib")?.status?.get())
    }

    @Test
    fun `a process that did not start says why`() {
        state.couldNotStart("No such file or directory")

        assertEquals(TestRunStatus.CouldNotStart("No such file or directory"), state.status.get())
    }

    @Test
    fun `the run takes the time from its start to its end`() {
        now += 1_500.milliseconds.inWholeNanoseconds
        assertEquals(1_500.milliseconds, state.elapsed())
        assertNull(state.total.get())

        state.ended(0, stopped = false)
        now += 1_000.milliseconds.inWholeNanoseconds

        assertEquals(1_500.milliseconds, state.total.get())
        assertEquals(1_500.milliseconds, state.elapsed())
    }

    @Test
    fun `a run that did not start took the time until then`() {
        now += 20.milliseconds.inWholeNanoseconds

        state.couldNotStart("no shell")

        assertEquals(20.milliseconds, state.total.get())
    }

    @Test
    fun `the log keeps every line in order`() {
        state.update(listOf("a", "b"), emptyList())
        state.update(listOf("c"), emptyList())

        assertEquals(listOf("a", "b", "c"), state.log)
    }

    @Test
    fun `beyond its line bound the log drops its oldest lines and says so first`() {
        val bounded = TestRunState("x", maxLogLines = 3, maxLogChars = 1_000)
        bounded.update(listOf("1", "2", "3"), emptyList())
        assertEquals(listOf("1", "2", "3"), bounded.log)

        bounded.update(listOf("4", "5"), emptyList())
        assertEquals(listOf(LOG_DROPPED, "3", "4", "5"), bounded.log)

        bounded.update(listOf("6"), emptyList())
        assertEquals(listOf(LOG_DROPPED, "4", "5", "6"), bounded.log)
    }

    @Test
    fun `beyond its character bound the log drops its oldest lines, also of the same batch`() {
        val bounded = TestRunState("x", maxLogLines = 100, maxLogChars = 6)
        bounded.update(listOf("aa", "bb", "cc"), emptyList())
        assertEquals(listOf("aa", "bb", "cc"), bounded.log)

        bounded.update(listOf("d", "eeeee", "f"), emptyList())

        assertEquals(listOf(LOG_DROPPED, "eeeee", "f"), bounded.log)
    }

    @Test
    fun `a batch alone over the line bound keeps its last lines`() {
        val bounded = TestRunState("x", maxLogLines = 2, maxLogChars = 1_000)
        bounded.update(listOf("old"), emptyList())

        bounded.update(listOf("1", "2", "3"), emptyList())

        assertEquals(listOf(LOG_DROPPED, "2", "3"), bounded.log)
    }
}
