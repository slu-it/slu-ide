package dev.sluide.pythontests.run

import dev.sluide.testruns.TestEvent.SuiteFinished
import dev.sluide.testruns.TestEvent.TestFinished
import dev.sluide.testruns.TestEvent.TestStarted
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestRunStatus
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Lines no runner.py writes, or writes wrongly: none of them throws or changes the tree. */
internal class PytestReportParserHostileTest {
    private val id = TestId("t.py", "test_a")

    @ParameterizedTest
    @CsvSource(
        "run,              ''",
        "pytestMissing,    ''",
        "collectionFailed, '\"file\":\"/w/project/b.py\"'",
    )
    fun `a name that only hashes like an event's is not that event`(
        name: String,
        fields: String,
    ) {
        val replay = Replay(listOf(started(), line(colliding(name), fields), finished(), line("ended")), 0)

        assertEquals(TestRunStatus.Passed, replay.status)
        assertEquals(listOf("t.py PASSED", "  test_a PASSED"), replay.tree())
    }

    @Test
    fun `a name that only hashes like ended does not make a report whole`() {
        val replay = Replay(listOf(started(), finished(), line(colliding("ended"))), 0)

        assertEquals("Results incomplete", (replay.status as TestRunStatus.BuildFailed).headline)
    }

    @Test
    fun `a name that only hashes like interrupted leaves an open test to the engine`() {
        val lines = listOf(started(), line(colliding("interrupted"), """"type":"Exit""""))

        val replay = Replay(lines, 7)

        assertEquals(listOf("t.py FAILED", "  test_a CRASHED (crashed)"), replay.tree())
    }

    @Test
    fun `a name that only hashes like collected, started or finished is not that event`() {
        val other = started(id = "t.py::test_b", names = """["test_b"]""")
        val lines =
            listOf(
                line(colliding("collected"), """"files":[{"file":"/w/project/t.py","tests":1}]"""),
                other.replace("\"started\"", "\"${colliding("started")}\""),
                started(),
                finished().replace("\"finished\"", "\"${colliding("finished")}\""),
            )

        val events = Replay(lines, 0).events

        assertTrue(events.none { it is TestFinished })
        assertEquals(listOf("test_a"), events.filterIsInstance<TestStarted>().map { it.id.name })
    }

    @Test
    fun `a collected that is none does not end a suite`() {
        val collected = line(colliding("collected"), """"files":[{"file":"/w/project/t.py","tests":1}]""")
        val lines = listOf(collected, started(), finished(), started(id = "t.py::test_b", names = """["test_b"]"""))

        val events = Replay(lines, 1).events

        assertTrue(events.none { it is SuiteFinished })
    }

    @ParameterizedTest
    @CsvSource("passed", "failed", "skipped", "xfailed", "xpassed", "crashed")
    fun `an outcome that only hashes like a known one is none`(outcome: String) {
        val replay = Replay(listOf(started(), finished(outcome = colliding(outcome))), 0)

        assertTrue(replay.events.none { it is TestFinished })
    }

    /** Another word with [word]'s hash: one more in the last but one character is 31 less in the last. */
    private fun colliding(word: String): String {
        val other = word.dropLast(2) + (word[word.length - 2] + 1) + (word.last() - 31)
        check(other != word && other.hashCode() == word.hashCode())
        return other
    }

    @ParameterizedTest
    @MethodSource("hostileLines")
    fun `a hostile line is skipped`(hostile: String) {
        val replay = Replay(listOf(hostile, started(), finished(), line("ended")), 0)

        assertEquals(TestRunStatus.Passed, replay.status)
        assertEquals(listOf("t.py PASSED", "  test_a PASSED"), replay.tree())
    }

    @Test
    fun `wrongly typed optional fields are left out`() {
        val replay =
            Replay(
                listOf(
                    started(more = ""","param":7,"definedIn":3,"line":"5""""),
                    finished(
                        outcome = "failed",
                        more =
                            ""","reason":[],"duration":"long","failures":{},"subtests":[1,{}],"output":[{"title":1}]""",
                    ),
                ),
                1,
            )

        val finished = replay.events.filterIsInstance<TestFinished>().single()
        assertNull(finished.duration)
        assertNull(finished.detail)
        assertEquals(
            ReportedTest(FOLDER.resolve("t.py"), listOf("test_a"), null, FOLDER.resolve("t.py"), null),
            replay.tests[id],
        )
    }

    @ParameterizedTest
    @CsvSource("-1", "1e400", "-1e400", "1000000000")
    fun `a duration that is none is left out`(duration: String) {
        val replay = Replay(listOf(started(), finished(more = ""","duration":$duration""")), 0)

        assertNull(
            replay.events
                .filterIsInstance<TestFinished>()
                .single()
                .duration,
        )
    }

    @Test
    fun `names of a megabyte and texts with line breaks arrive whole`() {
        val long = "x".repeat(1_000_000)
        val lines = listOf(started(names = """["$long","a::b[\n]"]"""), finished())

        val id =
            Replay(lines, 0)
                .events
                .filterIsInstance<TestFinished>()
                .single()
                .id

        assertEquals("$long::a::b[\n]", id.name)
    }

    private companion object {
        @JvmStatic
        fun hostileLines(): List<String> {
            val tooDeep = "[".repeat(100_000) + "]".repeat(100_000)
            val names = List(101) { "\"n\"" }.joinToString(",", "[", "]")
            return listOf(
                "",
                "{",
                "null",
                "[1]",
                "\"started\"",
                "{}",
                line("nonsense"),
                """{"event":7}""",
                tooDeep,
                """{"event":"started","x":$tooDeep}""",
                """{"${"k".repeat(1_000_000)}":1}""",
                line("started"),
                started(id = "t.py::other", names = "[]"),
                started(id = "t.py::other", names = """[1]"""),
                started(id = "t.py::other", names = """"test_a""""),
                started(id = "t.py::other", names = names),
                started(file = "relative.py"),
                started(file = "/w/\\u0000.py"),
                started().replace(""""id":"t.py::test_a"""", """"id":1"""),
                finished(id = "t.py::unknown"),
                finished(outcome = "exploded"),
                line("finished", """"outcome":"passed""""),
                line("collected", """"files":7"""),
                line("collected", """"files":[7,{},{"file":"/w/project/t.py","tests":"1"}]"""),
                line("collectionFailed"),
                line("collectionFailed", """"file":"relative.py""""),
                line("interrupted", """"type":5"""),
            )
        }
    }
}
