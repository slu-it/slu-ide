package dev.sluide.rustcommon

import java.nio.file.Files
import java.nio.file.Path

private val SKIPPED = setOf("target", "node_modules", "build", "out")

/**
 * Which folders [CargoTrustCheck] looks at, so that what the check covers and what a tool may start agree (the way
 * `GradleCoverage` does for Gradle). A folder is out of reach below a hidden folder, `target`, `node_modules`, `build`
 * or `out`, below a symlinked folder, or more than [MAX_DEPTH] levels down.
 */
object CargoCoverage {
    /** The levels below the project folder the trust check's walk goes down. */
    const val MAX_DEPTH = 8

    /** Whether the walk does not enter a folder called [name]: hidden, or one of the build and dependency folders. */
    fun skips(name: String): Boolean = name.startsWith(".") || name in SKIPPED

    /**
     * Whether the trust check's walk reaches [root] (a Cargo workspace or package root) in [projectFolder]: not in or
     * below a hidden, target, node_modules, build or out folder, not below a symlinked folder, at most 8 levels deep, and
     * with every level from the project folder down readable (the walk cannot list a folder it may not read).
     * Cheap: path checks plus a symlink lookup per level.
     */
    fun covers(
        root: Path,
        projectFolder: Path,
    ): Boolean {
        val top = projectFolder.toAbsolutePath().normalize()
        val dir = root.toAbsolutePath().normalize()
        if (!dir.startsWith(top)) return false
        if (unlistable(top)) return false
        if (dir == top) return true
        val relative = top.relativize(dir)
        if (relative.nameCount > MAX_DEPTH) return false
        return (1..relative.nameCount).all { levels ->
            val below = relative.subpath(0, levels)
            val level = top.resolve(below)
            !skips(below.fileName.toString()) && !Files.isSymbolicLink(level) && !unlistable(level)
        }
    }

    /** A folder that exists but cannot be read, which the walk cannot list and so skips. */
    private fun unlistable(folder: Path) = Files.exists(folder) && !Files.isReadable(folder)
}
