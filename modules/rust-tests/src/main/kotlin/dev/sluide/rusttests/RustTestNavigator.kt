package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.testruns.TestId
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** A place in a source file: [line] is 1-based, as `TestRuns.openFile` takes it. */
internal data class SourceLocation(
    val file: Path,
    val line: Int,
)

private val DOC_TEST_NAME = Regex("""^(.+?\.rs) - .+ \(line (\d+)\)$""")
private const val DOC_TESTS = "Doc-tests "
private const val UNIT_TESTS = "unittests "

/**
 * From a test of a run to its source (ADR 0217), reading files: call it off the FX thread.
 *
 * The suite key (`demo/unittests src/lib.rs`) names the package and the target's root file relative to it. A test
 * `a::b::tests::it_works` is in the longest module path that has a file below the root file's folder (`src/a/b.rs`,
 * `src/a/b/mod.rs`; integration tests have no crate prefix), and the rest of the path are inline `mod` blocks, which a
 * text scan finds, then the line of `fn it_works`. A doc test carries its file and the line of its opening fence in its
 * name. What is not found opens its file at the first line; no file (reading it fails), no location.
 */
internal class RustTestNavigator(
    private val workspace: CargoWorkspace,
) {
    fun locate(id: TestId): SourceLocation? =
        try {
            val pkgName = id.suite.substringBefore('/', "")
            val label = id.suite.substringAfter('/', "")
            val pkg = workspace.packages.firstOrNull { it.name == pkgName }
            when {
                pkg == null -> null
                label.startsWith(DOC_TESTS) -> docTest(id.name, pkg.manifest.parent)
                else -> test(pkg.manifest.parent.resolve(label.removePrefix(UNIT_TESTS)), id.name)
            }
        } catch (_: InvalidPathException) {
            null
        } catch (_: IOException) {
            null
        }

    private fun docTest(
        name: String,
        packageRoot: Path,
    ): SourceLocation? {
        val match = DOC_TEST_NAME.matchEntire(name) ?: return null
        val path = match.groupValues[1]
        val file =
            listOf(workspace.root, packageRoot)
                .map { it.resolve(path).normalize() }
                .firstOrNull { it.startsWith(workspace.root.normalize()) && Files.isRegularFile(it) } ?: return null
        return SourceLocation(file, match.groupValues[2].toInt())
    }

    private fun test(
        rootFile: Path,
        name: String,
    ): SourceLocation? {
        val segments = if (name.isEmpty()) emptyList() else name.split("::")
        val modules = segments.dropLast(1)
        val folder = rootFile.parent
        for (taken in modules.size downTo 1) {
            val relative = modules.take(taken).joinToString("/")
            val file =
                listOf(folder.resolve("$relative.rs"), folder.resolve(relative).resolve("mod.rs"))
                    .firstOrNull { Files.isRegularFile(it) }
            if (file != null) return SourceLocation(file, scan(file, modules.drop(taken), segments.lastOrNull()))
        }
        return SourceLocation(rootFile, scan(rootFile, modules, segments.lastOrNull()))
    }

    /** The 1-based line of `fn [function]` after the inline [modules] in [file]; 1 if any of them is not found. */
    private fun scan(
        file: Path,
        modules: List<String>,
        function: String?,
    ): Int {
        if (function == null) return 1
        val lines = Files.readAllLines(file, Charsets.UTF_8).map { if (it.trimStart().startsWith("//")) "" else it }
        var from = 0
        for (module in modules) {
            val block = Regex("""\bmod\s+${Regex.escape(module)}\s*(\{.*)?$""")
            from = (from until lines.size).firstOrNull { block.containsMatchIn(lines[it]) } ?: return 1
        }
        val declaration = Regex("""\bfn\s+${Regex.escape(function)}\b""")
        return (from until lines.size).firstOrNull { declaration.containsMatchIn(lines[it]) }?.plus(1) ?: 1
    }
}
