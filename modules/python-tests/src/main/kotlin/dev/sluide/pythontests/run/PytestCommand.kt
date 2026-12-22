package dev.sluide.pythontests.run

import dev.sluide.commandruns.ShellWords
import java.nio.file.Path

/** What one argument of a pytest run selects: a file or folder, a test or class in it, or one parameter case. */
internal data class PytestTarget(
    val file: Path,
    val names: List<String> = emptyList(),
    val parameter: String? = null,
)

/** A longer label is cut: a rerun of many cases would not fit the tab, the questions and the task row. */
private const val MAX_LABEL = 200

/**
 * [file] as pytest and python are given it from [folder]: relative to it, `./` in front of a name that would read as an
 * option or an argument file (`@`, pytest 8.2), absolute if outside; empty for the folder itself.
 */
private fun fileArgument(
    folder: Path,
    file: Path,
): String {
    if (!file.startsWith(folder)) return file.toString()
    val relative = folder.relativize(file).toString()
    return if (relative.startsWith("-") || relative.startsWith("@")) "./$relative" else relative
}

/**
 * The argument that selects [target] in a run in [folder]: its node id, or `null` for the folder itself, which gets no
 * argument so that `testpaths` counts.
 */
internal fun pytestArgument(
    folder: Path,
    target: PytestTarget,
): String? {
    val file = fileArgument(folder, target.file).ifEmpty { return null }
    val names = target.names.joinToString("") { "::$it" }
    val parameter = target.parameter?.let { "[$it]" }.orEmpty()
    return file + names + parameter
}

private fun quoted(words: List<String>) = words.joinToString(" ", transform = ShellWords::quote)

/** `<python> <runner.py> <arguments>`, every word quoted for the shell. */
internal fun pytestCommandLine(
    python: String,
    runner: Path,
    arguments: List<String>,
): String = quoted(listOf(python, runner.toString()) + arguments)

/** How a run is named: the command the user would type. */
internal fun pytestLabel(arguments: List<String>): String {
    val label = (listOf("pytest") + arguments).joinToString(" ")
    if (label.length <= MAX_LABEL) return label
    val cut = label.take(MAX_LABEL - 1)
    return (if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut) + "…"
}

/** `<python> <script>` for a run of [script] in [folder]. */
internal fun scriptCommandLine(
    python: String,
    folder: Path,
    script: Path,
): String = quoted(listOf(python, fileArgument(folder, script)))
