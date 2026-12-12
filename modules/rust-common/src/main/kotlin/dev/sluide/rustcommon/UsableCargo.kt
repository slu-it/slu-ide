package dev.sluide.rustcommon

import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * The cargo [path] names, if it can be run: an absolute path (a relative one would be looked up in the process's
 * working directory) to an executable regular file; null for no path, one that is none of that or not a path at all.
 * The one check of the lookup ([CargoToolchains]) and of the runs, so that they take the same `rust.cargo.path`.
 */
fun usableCargo(path: String?): Path? {
    if (path == null) return null
    return try {
        Path.of(path).takeIf { it.isAbsolute && Files.isRegularFile(it) && Files.isExecutable(it) }
    } catch (_: InvalidPathException) {
        null
    }
}
