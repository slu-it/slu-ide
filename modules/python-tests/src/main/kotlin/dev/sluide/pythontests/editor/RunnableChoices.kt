package dev.sluide.pythontests.editor

import dev.sluide.pythontests.PythonRunKind
import dev.sluide.pythontests.PythonRunnable

/** The menu item that runs the tests of the file, also before a scan found anything. */
internal const val RUN_TESTS_IN_FILE = "Run Tests in File"

/** A runnable with the text of its menu item and ▶ tooltip. Equal marks look the same. */
internal data class PythonMark(
    val label: String,
    val runnable: PythonRunnable,
)

/** What the context menu of a Python file offers, in order. */
internal sealed interface PythonChoice {
    /** Runs one of the scanned runnables. */
    data class Runnable(
        val mark: PythonMark,
    ) : PythonChoice

    /** [RUN_TESTS_IN_FILE]. */
    data object File : PythonChoice
}

/** "Run Test test_add", "Run Tests in Class TestCart", "Run main.py" ([fileName]). */
internal fun runLabel(
    runnable: PythonRunnable,
    fileName: String,
): String =
    when (runnable.kind) {
        PythonRunKind.TEST -> "Run Test ${runnable.names.last()}"
        PythonRunKind.CLASS -> "Run Tests in Class ${runnable.names.last()}"
        PythonRunKind.MAIN -> "Run $fileName"
    }

/** Narrower first. */
private val narrowest = compareBy<PythonRunnable> { it.lines.last - it.lines.first }

/** The ▶ of each line: the runnable named there, the narrowest if several are. */
internal fun playMarks(
    runnables: List<PythonRunnable>,
    fileName: String,
): Map<Int, PythonMark> =
    runnables
        .groupBy { it.nameLine }
        .mapValues { (_, named) -> named.minWith(narrowest).let { PythonMark(runLabel(it, fileName), it) } }

/**
 * The menu of [line]: the innermost test whose lines hold it, the innermost class that does, [RUN_TESTS_IN_FILE] if
 * [fileApplies], and the file's main block, whatever the line.
 */
internal fun runChoices(
    runnables: List<PythonRunnable>,
    line: Int,
    fileName: String,
    fileApplies: Boolean,
): List<PythonChoice> {
    fun choice(runnable: PythonRunnable?) =
        runnable?.let { PythonChoice.Runnable(PythonMark(runLabel(it, fileName), it)) }

    fun innermost(kind: PythonRunKind) =
        choice(runnables.filter { it.kind == kind && line in it.lines }.minWithOrNull(narrowest))

    return listOfNotNull(
        innermost(PythonRunKind.TEST),
        innermost(PythonRunKind.CLASS),
        PythonChoice.File.takeIf { fileApplies },
        choice(runnables.firstOrNull { it.kind == PythonRunKind.MAIN }),
    )
}
