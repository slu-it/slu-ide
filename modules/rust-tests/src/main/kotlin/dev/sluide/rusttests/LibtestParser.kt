package dev.sluide.rusttests

import dev.sluide.testruns.TestEvent
import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestOutputParser
import dev.sluide.testruns.TestStatus

private val RUNNING = Regex("""^ {3,}Running (.+) \((.+)\)\s*$""")
private val DOC_TESTS = Regex("""^ {3,}Doc-tests (\S+)\s*$""")
private val TEST_RESULT = Regex("""^test (.+) \.\.\. (ok|FAILED|ignored(?:, (.*))?|bench:\s*(.*))$""")
private val SUITE_RESULT = Regex("""^test result: (ok|FAILED)\. \d+ passed;""")
private val BLOCK_HEADER = Regex("""^---- (.+) stdout ----$""")
private val MODE_SUFFIXES = listOf(" - compile fail", " - compile", " - should panic")
private val BUILD_DIR = Regex("""[/\\]build[/\\]([^/\\]+)[/\\][0-9A-Za-z]+[/\\]out[/\\]""")
private val ERROR_LINE = Regex("""^error(\[\w+])?: .*""")
internal const val MAX_BLOCK_CHARS = 2 * 1024 * 1024
private const val COULD_NOT_COMPILE = "error: could not compile"

/**
 * Reads the plain output of `cargo test` and `cargo bench` (libtest, run with `--show-output`; ADR 0217): a suite per
 * test binary, a result line per test, the captured output of each test in its `---- name stdout ----` block, a
 * `test result:` line per suite. One instance per run.
 *
 * A suite's key is `<package>/<cargo's text>` (`demo/unittests src/lib.rs`): two packages both print `Running
 * unittests src/lib.rs`, and only the executable's path tells them apart, `build/<package>/<hash>/out/` with cargo 1.100
 * or `deps/<crate>-<hash>` before it ([crateToPackage] maps a crate name to its package then); `Doc-tests <crate>` names
 * a library crate, [docCrateToPackage]. The shown label is
 * cargo's text, prefixed with the package when the run [spansPackages].
 *
 * Lines it does not know give no events; nothing here throws.
 */
class LibtestParser(
    private val spansPackages: Boolean,
    private val crateToPackage: Map<String, String> = emptyMap(),
    private val docCrateToPackage: Map<String, String> = crateToPackage,
    private val maxBlockChars: Int = MAX_BLOCK_CHARS,
) : TestOutputParser {
    private var suite: String? = null
    private var startedAny = false
    private var buildFailed = false
    private var firstError: String? = null
    private var block: Block? = null

    private class Block(
        val id: TestId,
    ) {
        val lines = mutableListOf<String>()
        var chars = 0
        var cut = false
    }

    override fun line(line: String): List<TestEvent> {
        val events = mutableListOf<TestEvent>()
        val current = suite
        val open = block
        // libtest prints the captured blocks after the last test and before the suite's result: while one is open, a
        // line that looks like a suite start is the test's own output.
        val running = if (open == null) RUNNING.matchEntire(line) else null
        val docTests = if (open == null) DOC_TESTS.matchEntire(line) else null
        val header = BLOCK_HEADER.matchEntire(line)
        // The name lists follow a blank line: a captured "failures:" right after text is output.
        val atBoundary = open == null || open.lines.lastOrNull()?.isBlank() != false
        when {
            running != null -> {
                startSuite(events, running.groupValues[1], packageOfExecutable(running.groupValues[2]))
            }

            docTests != null -> {
                startDocTests(events, docTests.groupValues[1])
            }

            current == null -> {
                beforeSuite(events, line)
            }

            header != null -> {
                flush(events)
                block = Block(TestId(current, header.groupValues[1]))
            }

            SUITE_RESULT.containsMatchIn(line) -> {
                flush(events)
                events += TestEvent.SuiteFinished(current)
                suite = null
            }

            atBoundary && (line.trimEnd() == "successes:" || line.trimEnd() == "failures:") -> {
                flush(events)
            }

            open != null -> {
                add(open, line)
            }

            else -> {
                result(events, current, line)
            }
        }
        return events
    }

    override fun ended(exitCode: Int): List<TestEvent> {
        val events = mutableListOf<TestEvent>()
        finishOpenSuite(events)
        val error = firstError
        if (exitCode != 0 && !startedAny && !buildFailed && error != null) events += TestEvent.BuildFailed(error)
        return events
    }

    private fun startSuite(
        events: MutableList<TestEvent>,
        cargoText: String,
        pkg: String,
    ) {
        finishOpenSuite(events)
        val key = "$pkg/$cargoText"
        suite = key
        startedAny = true
        events += TestEvent.SuiteStarted(key, if (spansPackages) "$pkg: $cargoText" else cargoText)
    }

    private fun startDocTests(
        events: MutableList<TestEvent>,
        crate: String,
    ) = startSuite(events, "Doc-tests $crate", docCrateToPackage[crate] ?: crate)

    /** Before the first suite, and between suites: only a failed build matters. */
    private fun beforeSuite(
        events: MutableList<TestEvent>,
        line: String,
    ) {
        if (buildFailed || startedAny) return
        if (line.startsWith(COULD_NOT_COMPILE)) {
            buildFailed = true
            events += TestEvent.BuildFailed(line)
        } else if (firstError == null && ERROR_LINE.matches(line)) {
            firstError = line
        }
    }

    private fun result(
        events: MutableList<TestEvent>,
        current: String,
        line: String,
    ) {
        val match = TEST_RESULT.matchEntire(line) ?: return
        val (name, outcome) = match.destructured
        val bench = match.groups[4]?.value
        val reason = match.groups[3]?.value
        val (status, detail) =
            when {
                bench != null -> TestStatus.PASSED to "bench: " + bench.trim().replace(Regex("\\s+"), " ")
                outcome == "ok" -> TestStatus.PASSED to null
                outcome == "FAILED" -> TestStatus.FAILED to null
                else -> TestStatus.IGNORED to reason
            }
        events += TestEvent.TestFinished(TestId(current, testName(name)), status, detail)
    }

    /** Libtest pads benchmark names to the longest and marks doc tests by mode (`- compile`, `- should panic`). */
    private fun testName(printed: String): String {
        val name = printed.trimEnd()
        val suffix = MODE_SUFFIXES.firstOrNull { name.endsWith(it) } ?: return name
        return name.removeSuffix(suffix)
    }

    /** Keeps the block's lines up to [maxBlockChars] characters (the count only grows, so a block stays cut). */
    private fun add(
        open: Block,
        line: String,
    ) {
        open.chars += line.length + 1
        if (open.chars > maxBlockChars) open.cut = true else open.lines += line
    }

    /** Ends the open block: its lines without the blank ones around them are the test's output. */
    private fun flush(events: MutableList<TestEvent>) {
        val open = block ?: return
        block = null
        val text =
            open.lines
                .dropWhile { it.isBlank() }
                .dropLastWhile { it.isBlank() }
                .plus(if (open.cut) listOf("[output cut: more than $maxBlockChars characters]") else emptyList())
                .joinToString("\n")
        if (text.isNotEmpty()) events += TestEvent.TestOutput(open.id, text)
    }

    /** A suite that has no `test result:` when the next one starts or the output ends: the process died in it. */
    private fun finishOpenSuite(events: MutableList<TestEvent>) {
        flush(events)
        suite?.let { events += TestEvent.SuiteFinished(it, crashed = true) }
        suite = null
    }

    private fun packageOfExecutable(executable: String): String {
        BUILD_DIR.findAll(executable).lastOrNull()?.let { return it.groupValues[1] }
        val file = executable.substringAfterLast('/').substringAfterLast('\\').removeSuffix(".exe")
        val crate = file.substringBeforeLast('-')
        return crateToPackage[crate] ?: crate
    }
}
