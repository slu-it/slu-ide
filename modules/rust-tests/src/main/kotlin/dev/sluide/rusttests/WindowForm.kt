package dev.sluide.rusttests

import java.io.IOException
import java.nio.file.Path

/**
 * Paths of one workspace as the window knows them. `cargo metadata` runs on the real path of the root, so the workspace
 * holds real paths, while the editor tabs, the explorer and the terminals use the form the project was opened under (a
 * link on the way, such as `/tmp` on macOS). The window compares paths in its form only, so everything a request
 * hands to it goes through [of]: the [real] root's place in a path is replaced by the [window] root.
 */
internal class WindowForm(
    /** The workspace root as the window names it. */
    val window: Path,
    private val real: Path,
) {
    /** [path] with the real root replaced by the window's; a path outside the real root stays as it is. */
    fun of(path: Path): Path {
        val normal = path.normalize()
        return if (normal.startsWith(real)) window.resolve(real.relativize(normal)).normalize() else path
    }

    companion object {
        /**
         * The form of the workspace of a runnable. rust-analyzer names its root [given], perhaps by its real path. The
         * window's root is the nearest folder above [file] (the editor's, in the window's form) whose real path is that of
         * [given]; none: [given] as it is. Reads the file system: off the FX thread.
         */
        fun forRunnable(
            given: Path,
            file: Path,
        ): WindowForm {
            val real = realOf(given)
            val folders = generateSequence(file.toAbsolutePath().normalize().parent) { it.parent }
            val window = folders.firstOrNull { realOf(it) == real } ?: given
            return WindowForm(window, real)
        }

        /**
         * [path] absolute and normalized with its links resolved as far as it exists, the rest appended: a file that is
         * gone (an unsaved editor's) still compares with the real paths cargo prints.
         */
        fun realOf(path: Path): Path {
            val absolute = path.toAbsolutePath().normalize()
            var existing: Path = absolute
            while (true) {
                try {
                    return existing.toRealPath().resolve(existing.relativize(absolute)).normalize()
                } catch (_: IOException) {
                    // The file system root always resolves, so the walk up ends there at the latest.
                    existing = checkNotNull(existing.parent) { "The root of $absolute does not resolve" }
                }
            }
        }
    }
}
