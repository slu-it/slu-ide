package dev.sluide.pythontests.run

import dev.sluide.testruns.TestId
import java.nio.file.Path

/** A test as pytest reported it, with real paths. */
internal data class ReportedTest(
    /** The test file that collected it. */
    val file: Path,
    /** Its classes, then its function. */
    val names: List<String>,
    /** The id of its parameter case (`1-2-3`, perhaps empty); `null` if it has no parameters. */
    val parameter: String?,
    /** The file that defines it: another one than [file] for an inherited test. */
    val definedIn: Path,
    /** The 0-based line of its first decorator or its `def` in [definedIn], if known. */
    val line: Int?,
)

/** What decided how a run's pytest was set up: its config file (`null`: none), rootdir and confcutdir, as it reported them. */
internal data class RunSettings(
    val inifile: Path?,
    val rootdir: Path,
    val confcutdir: Path?,
)

/**
 * The tests pytest reported in the runs of one request and its reruns: the parser writes them, a rerun of the failed
 * tests and the way to a test's source read them. FX thread.
 */
internal class ReportedTests {
    private val tests = mutableMapOf<TestId, ReportedTest>()

    /** Those of the request's own run, which its reruns pass back to pytest; `null` until it reported them. */
    var settings: RunSettings? = null

    operator fun get(id: TestId): ReportedTest? = tests[id]

    operator fun set(
        id: TestId,
        test: ReportedTest,
    ) {
        tests[id] = test
    }
}
