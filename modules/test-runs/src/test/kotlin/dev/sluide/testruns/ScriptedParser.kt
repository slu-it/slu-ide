package dev.sluide.testruns

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * A parser for tests that reads one event per line of a small script; other lines are plain output:
 * `suite <key> <label>`, `start <suite> <name>`, `ok|fail|ignore <suite> <name> [detail]`,
 * `took <suite> <name> <milliseconds> [detail]` (a passed test with its duration), `out <suite> <name> <text>` (`\n` in the text for a
 * line break), `end <suite>`, `crash <suite>`, `build <message>`.
 */
internal class ScriptedParser : TestOutputParser {
    override fun line(line: String): List<TestEvent> {
        val words = line.split(" ")
        val rest = { from: Int -> words.drop(from).joinToString(" ") }
        val id = { TestId(words[1], words[2]) }
        val detail = { rest(3).ifEmpty { null } }
        val event: TestEvent? =
            when (words[0]) {
                "suite" -> TestEvent.SuiteStarted(words[1], rest(2))
                "start" -> TestEvent.TestStarted(id())
                "took" -> took(id(), words[3].toLong().milliseconds, rest(4).ifEmpty { null })
                "ok" -> TestEvent.TestFinished(id(), TestStatus.PASSED, detail())
                "fail" -> TestEvent.TestFinished(id(), TestStatus.FAILED, detail())
                "ignore" -> TestEvent.TestFinished(id(), TestStatus.IGNORED, detail())
                "out" -> TestEvent.TestOutput(id(), rest(3).replace("\\n", "\n"))
                "end" -> TestEvent.SuiteFinished(words[1])
                "crash" -> TestEvent.SuiteFinished(words[1], crashed = true)
                "build" -> TestEvent.BuildFailed(rest(1))
                else -> null
            }
        return listOfNotNull(event)
    }

    private fun took(
        id: TestId,
        duration: Duration,
        detail: String?,
    ) = TestEvent.TestFinished(id, TestStatus.PASSED, detail, duration = duration)

    override fun ended(exitCode: Int): List<TestEvent> = emptyList()
}
