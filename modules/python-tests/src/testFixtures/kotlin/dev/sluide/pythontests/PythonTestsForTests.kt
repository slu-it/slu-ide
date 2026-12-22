package dev.sluide.pythontests

import dev.sluide.pythontests.run.RunnerScript
import dev.sluide.testruns.TestRuns
import java.nio.file.Path

/**
 * The [PythonTests] of a window, for another module's test of it: the pytest runner is written below [runnerCache], not
 * into the user's `~/.sluide`.
 */
fun pythonTestsWritingTo(
    testRuns: TestRuns,
    runnerCache: Path,
): PythonTests = PythonTests(testRuns, RunnerScript(runnerCache))
