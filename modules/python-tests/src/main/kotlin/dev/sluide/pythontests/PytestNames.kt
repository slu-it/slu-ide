package dev.sluide.pythontests

import java.nio.file.Path

/**
 * A glob takes up to name length times pattern length steps. With the limit on a config's patterns this keeps a
 * file of long names fast; pytest's limit is none, but no one names a test so long.
 */
private const val MAX_GLOB_NAME = 200

/** Which names pytest collects: its `python_files`, `python_classes` and `python_functions`. */
class PytestNames(
    val files: List<String>,
    val classes: List<String>,
    val functions: List<String>,
) {
    private val fileGlobs by lazy { files.map { pattern -> FilePattern(pattern) } }
    private val classGlobs by lazy { NamePatterns(classes) }
    private val functionGlobs by lazy { NamePatterns(functions) }

    /** Whether [file] is a test file: pytest collects `.py` files only, whatever the patterns say. */
    fun collects(file: Path): Boolean {
        val name = (file.fileName ?: return false).toString()
        // pytest goes by the suffix, and a file named `.py` alone has none.
        return name.endsWith(".py") && name != ".py" && fileGlobs.any { it.matches(name, file) }
    }

    internal fun isTestClass(name: String): Boolean = classGlobs.matches(name)

    internal fun isTestFunction(name: String): Boolean = functionGlobs.matches(name)

    /** A pattern with a `/` is matched against the end of the full path, any other against the name. */
    private class FilePattern(
        pattern: String,
    ) {
        private val onPath = '/' in pattern
        private val glob = Glob(if (onPath && !pattern.startsWith("/")) "*/$pattern" else pattern)

        fun matches(
            name: String,
            file: Path,
        ) = glob.matches(if (onPath) file.toAbsolutePath().normalize().toString() else name)
    }

    /** A name matches by prefix, or as a glob when the pattern holds `*`, `?` or `[`. */
    private class NamePatterns(
        private val patterns: List<String>,
    ) {
        private val globs = patterns.filter { pattern -> pattern.any { it in "*?[" } }.map(::Glob)

        fun matches(name: String) =
            patterns.any(name::startsWith) || (name.length <= MAX_GLOB_NAME && globs.any { it.matches(name) })
    }

    companion object {
        /** pytest's own defaults. */
        val DEFAULTS = PytestNames(listOf("test_*.py", "*_test.py"), listOf("Test"), listOf("test"))
    }
}
