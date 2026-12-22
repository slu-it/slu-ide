package dev.sluide.pythontests

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

/** The config files pytest looks for in a folder, the one that wins first. */
private val CONFIG_FILES =
    listOf("pytest.toml", ".pytest.toml", "pytest.ini", ".pytest.ini", "pyproject.toml", "tox.ini", "setup.cfg")

private const val PYPROJECT = "pyproject.toml"

/** More of a config file is not read, and a longer one counts as broken. */
private const val MAX_CONFIG_BYTES = 1 shl 20

private val shared = PytestConfigs(::readConfig)

/**
 * What pytest's config above [path] (a file or a folder) says; [PytestNames.DEFAULTS] without one. The folders from
 * [path] up to the root of the file system are asked, and the first that holds a config for pytest wins, by the rules
 * of pytest 9 for every version. A broken config gives the defaults: pytest would not run with it either. Small disk
 * IO (stats; a file is read again only when its time or size changed).
 */
fun pytestNames(path: Path): PytestNames = shared.namesFor(path)

/** [pytestNames] with its cache; [read] and [capacity] are for tests. Safe to use from several threads. */
internal class PytestConfigs(
    private val read: (Path) -> ByteArray,
    private val capacity: Int = 128,
) {
    /** `names` is null for a file that holds nothing for pytest. */
    private class Cached(
        val modified: FileTime,
        val size: Long,
        val names: PytestNames?,
    )

    /** In the order of the last use, the longest unused first. */
    private val cache = LinkedHashMap<Path, Cached>(16, 0.75f, true)

    /** See [holdsPytestConfig]. */
    fun holdsConfig(folder: Path): Boolean =
        Files.isRegularFile(folder.resolve(PYPROJECT)) ||
            CONFIG_FILES.any { namesIn(folder.resolve(it)) != null }

    fun namesFor(path: Path): PytestNames {
        // A file holds no config, so asking a file path for one finds nothing and the search goes on above it.
        return generateSequence(path.toAbsolutePath().normalize()) { it.parent }
            .flatMap { folder -> CONFIG_FILES.asSequence().map(folder::resolve) }
            .firstNotNullOfOrNull(::namesIn) ?: PytestNames.DEFAULTS
    }

    /** What [file] says; null if it is no config for pytest, or no regular file (a named pipe would block). */
    @Synchronized
    private fun namesIn(file: Path): PytestNames? {
        val attributes =
            try {
                Files.readAttributes(file, BasicFileAttributes::class.java)
            } catch (_: IOException) {
                return null
            }
        if (!attributes.isRegularFile) return null
        cache[file]
            ?.takeIf { it.modified == attributes.lastModifiedTime() && it.size == attributes.size() }
            ?.let { return it.names }
        val bytes =
            try {
                read(file)
            } catch (_: IOException) {
                return PytestNames.DEFAULTS
            }
        val names =
            if (bytes.size > MAX_CONFIG_BYTES) PytestNames.DEFAULTS else parseConfig(file.fileName.toString(), bytes)
        cache[file] = Cached(attributes.lastModifiedTime(), attributes.size(), names)
        if (cache.size > capacity) cache.remove(cache.keys.first())
        return names
    }
}

/** The bytes of [file], one more than the limit at most, so that a longer file shows. */
internal fun readConfig(file: Path): ByteArray = Files.newInputStream(file).use { it.readNBytes(MAX_CONFIG_BYTES + 1) }

/**
 * Whether pytest would take a file of [folder] as its config: one [pytestNames] reads, or any `pyproject.toml`, which
 * pytest 8.1 and later take without a table of theirs.
 */
internal fun holdsPytestConfig(folder: Path): Boolean = shared.holdsConfig(folder)
