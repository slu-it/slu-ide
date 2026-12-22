package dev.sluide.pythontests.run

import dev.sluide.testruns.TestRunReplay
import java.nio.file.Path

/** The working folder the recordings' PROJECT stands for. */
internal val FOLDER: Path = Path.of("/w/project")

/** The report lines of `pytest/[name].jsonl`, with the placeholders as paths below [FOLDER]. */
internal fun recording(name: String): List<String> =
    checkNotNull(Replay::class.java.getResource("/pytest/$name.jsonl")) { "no recording $name" }
        .readText()
        .replace("SCRATCH/projects/realproject", FOLDER.toString())
        .replace("PROJECT", FOLDER.toString())
        .lines()
        .filter { it.isNotEmpty() }

/** A run of the report [lines] through the parser and the engine; [tests] is what the parser keeps of them. */
internal class Replay(
    lines: List<String>,
    exit: Int,
    stopped: Boolean = false,
    val tests: ReportedTests = ReportedTests(),
) {
    private val run = TestRunReplay(PytestReportParser(FOLDER, ".venv", tests), lines, exit = exit, stopped = stopped)

    val state get() = run.state

    val events get() = run.events

    val status get() = run.status

    val counts get() = run.counts

    fun tree() = run.tree()
}
