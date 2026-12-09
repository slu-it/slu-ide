package dev.sluide.editors.markupediting

import java.nio.file.Path

/**
 * The path from [folder] to [target] with `/` on every OS, `..` where it goes up, `.` for the folder itself; for
 * another Windows drive the absolute path. Both absolute and normalized; no file system access.
 */
fun relativePath(
    target: Path,
    folder: Path,
): String {
    val relative =
        try {
            folder.relativize(target)
        } catch (_: IllegalArgumentException) {
            // No relative path between different roots (Windows drives): the absolute path.
            val root = target.root
            return (if (root == null) "" else root.toString().replace('\\', '/')) + names(target)
        }
    return if (relative.toString().isEmpty()) "." else names(relative)
}

private fun names(path: Path): String = (0 until path.nameCount).joinToString("/") { path.getName(it).toString() }
