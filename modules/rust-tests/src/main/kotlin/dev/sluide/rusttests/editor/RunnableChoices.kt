package dev.sluide.rusttests.editor

import dev.sluide.rusttests.RunnableKind
import dev.sluide.rusttests.RustRunnable

/** The menu item that runs the tests of the file through the path mapping, also without rust-analyzer. */
internal const val RUN_TESTS_IN_FILE = "Run Tests in File"

/** The label of [runnable]'s menu item and ▶ tooltip ("Run Test it_works", "Run Tests in Module tests"). */
internal fun runLabel(runnable: RustRunnable): String =
    when (runnable.kind) {
        RunnableKind.TEST -> "Run Test ${runnable.name.substringAfterLast("::")}"
        RunnableKind.MODULE -> "Run Tests in Module ${runnable.name}"
        RunnableKind.DOC_TEST -> "Run Doc Test ${runnable.name}"
        RunnableKind.BENCH -> "Run Benchmark ${runnable.name}"
        RunnableKind.BINARY -> "Run ${runnable.name}"
    }

/**
 * Narrower first. Runnables' lines nest or lie apart (Rust items do not overlap), so two as wide that hold one line
 * have the same lines.
 */
private val narrowest = compareBy<RustRunnable> { it.lines.last - it.lines.first }

/** The runnable the menu offers on [line]: the innermost one whose lines hold it, not a whole-file one. */
internal fun innermostAt(
    runnables: List<RustRunnable>,
    line: Int,
): RustRunnable? = runnables.filter { !it.wholeFile && line in it.lines }.minWithOrNull(narrowest)

/** The ▶ of each line: the runnable named there, the narrowest when several are; none for whole-file ones. */
internal fun playMarks(runnables: List<RustRunnable>): Map<Int, RustRunnable> =
    runnables.filterNot { it.wholeFile }.groupBy { it.nameLine }.mapValues { (_, named) -> named.minWith(narrowest) }

/** What the context menu of a Rust file offers, in order. */
internal sealed interface RunChoice {
    /** Runs one of rust-analyzer's runnables. */
    data class Runnable(
        val runnable: RustRunnable,
    ) : RunChoice

    /** [RUN_TESTS_IN_FILE]. */
    data object File : RunChoice
}

/**
 * The menu of a line: the [innermostAt] runnable on [line] first, then [RUN_TESTS_IN_FILE] if [fileApplies] (the file
 * lies in a Cargo package, `RustTests.appliesTo`).
 */
internal fun runChoices(
    runnables: List<RustRunnable>,
    line: Int,
    fileApplies: Boolean,
): List<RunChoice> =
    listOfNotNull(innermostAt(runnables, line)?.let(RunChoice::Runnable), RunChoice.File.takeIf { fileApplies })
