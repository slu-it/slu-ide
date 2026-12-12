package dev.sluide.rustcommon

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private const val MAX_TOML_BYTES = 1 shl 20
private val WORKSPACE_HEADER = Regex("""^\s*\[\s*workspace\s*]\s*(#.*)?$""")
private val ANY_HEADER = Regex("""^\s*\[""")
private val EXCLUDE = Regex("""(?m)^\s*exclude\s*=\s*\[([^\]]*)]""")
private val QUOTED = Regex(""""([^"]*)"|'([^']*)'""")

/**
 * Where Cargo packages and workspaces are in a project, found by reading only the files on the way up from a file; no
 * directory is listed. The paths are normalized and absolute before they are compared.
 */
object CargoRoots {
    /** Nearest folder from [file]'s folder up to and including [projectFolder] that holds a Cargo.toml; null if none or [file] is outside [projectFolder]. */
    fun packageRoot(
        file: Path,
        projectFolder: Path,
    ): Path? {
        val top = projectFolder.toAbsolutePath().normalize()
        return generateSequence(file.toAbsolutePath().normalize().parent) { it.parent }
            .takeWhile { it.startsWith(top) }
            .firstOrNull { Files.isRegularFile(it.resolve(CARGO_TOML)) }
    }

    /**
     * The Cargo workspace root for [packageRoot]: from [packageRoot] itself up to [projectFolder], the first Cargo.toml
     * with a `[workspace]` table header wins, unless its `exclude` array lists the package's path relative to that folder
     * (or a folder above it). [packageRoot] itself when it is in no workspace.
     *
     * Only the exact header `[workspace]` (spaces inside the brackets and a trailing comment allowed) counts: Cargo
     * needs it for `[workspace.dependencies]` and the other `[workspace.*]` tables to be valid, so a file with only
     * those is not a root. At most 1 MiB of each file is read, and a file that is not a regular file (a named pipe
     * would block) or cannot be read has no `[workspace]`.
     *
     * Not handled: an explicit `members` entry that overrides an `exclude`, `package.workspace = "..."` pointers to
     * another root, and inline or dotted forms of `workspace` (`workspace = { ... }`, `workspace.members = [...]`).
     */
    fun workspaceRoot(
        packageRoot: Path,
        projectFolder: Path,
    ): Path = workspaceRoot(packageRoot, projectFolder, CargoManifests())

    /** As the public one, reading each manifest through [manifests], so a caller with many packages reads each once. */
    internal fun workspaceRoot(
        packageRoot: Path,
        projectFolder: Path,
        manifests: CargoManifests,
    ): Path {
        val top = projectFolder.toAbsolutePath().normalize()
        val start = packageRoot.toAbsolutePath().normalize()
        return generateSequence(start) { it.parent }
            .takeWhile { it.startsWith(top) }
            .firstOrNull { dir ->
                val manifest = manifests.of(dir)
                manifest.workspace && !manifest.excludes(dir.relativize(start))
            } ?: start
    }

    /** The lines of [toml], at most 1 MiB; null if it is not a regular file (a named pipe would block) or unreadable. */
    internal fun readManifest(toml: Path): List<String>? {
        if (!Files.isRegularFile(toml)) return null
        return try {
            Files
                .newInputStream(toml)
                .use { it.readNBytes(MAX_TOML_BYTES) }
                .toString(Charsets.UTF_8)
                .lines()
        } catch (_: IOException) {
            null
        }
    }

    /** The strings of `exclude = [...]` in the `[workspace]` table; the array may span lines. */
    internal fun excludedPaths(lines: List<String>): List<String> {
        val table = StringBuilder()
        var inWorkspace = false
        for (raw in lines) {
            val line = withoutComment(raw)
            if (ANY_HEADER.containsMatchIn(line)) {
                inWorkspace = WORKSPACE_HEADER.matches(line)
            } else if (inWorkspace) {
                table.append(line).append('\n')
            }
        }
        return EXCLUDE
            .find(table)
            ?.let { array ->
                QUOTED
                    .findAll(array.groupValues[1])
                    .map {
                        it.groupValues[1]
                            .ifEmpty { it.groupValues[2] }
                            .removePrefix("./")
                            .trimEnd('/')
                    }.toList()
            }.orEmpty()
    }

    /** [line] without a trailing `# comment` that is not inside a quoted string. */
    private fun withoutComment(line: String): String {
        var quote = ' '
        for ((i, c) in line.withIndex()) {
            when {
                quote != ' ' -> if (c == quote) quote = ' '
                c == '"' || c == '\'' -> quote = c
                c == '#' -> return line.substring(0, i)
            }
        }
        return line
    }

    internal const val CARGO_TOML = "Cargo.toml"

    internal fun isWorkspaceHeader(line: String) = WORKSPACE_HEADER.matches(line)
}

/**
 * What the `Cargo.toml` of folders says about a workspace, read through [reader] and remembered per folder, so that one
 * check over many packages reads each manifest once.
 */
internal class CargoManifests(
    private val reader: (Path) -> List<String>? = CargoRoots::readManifest,
) {
    /** Whether the manifest has a `[workspace]` header ([workspace]) and the paths its `exclude` lists. */
    class Manifest(
        val workspace: Boolean,
        private val excluded: List<String>,
    ) {
        /** Whether [relative] is one of the excluded paths or below one. */
        fun excludes(relative: Path): Boolean {
            val path = relative.joinToString("/")
            return excluded.any { path == it || path.startsWith("$it/") }
        }
    }

    private val manifests = HashMap<Path, Manifest>()

    fun of(dir: Path): Manifest =
        manifests.getOrPut(dir) {
            val lines = reader(dir.resolve(CargoRoots.CARGO_TOML))
            if (lines == null || lines.none { CargoRoots.isWorkspaceHeader(it) }) {
                Manifest(false, emptyList())
            } else {
                Manifest(true, CargoRoots.excludedPaths(lines))
            }
        }
}
