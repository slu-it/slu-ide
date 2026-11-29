package dev.sluide.ide.codeintelligence

import dev.sluide.ide.conversions.writeAtomically
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/** The longest name (in characters) of a copy's file, before `.json`. */
private const val MAX_COPY_NAME = 80

/**
 * The file name of the copy of the schema called [name]: every character outside `[A-Za-z0-9._-]` is replaced by `_`
 * (so no separator, quote or control character gets in), at most 80 characters, plus `.json`; an empty name becomes
 * `schema`.
 */
internal fun schemaCopyName(name: String): String {
    val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(MAX_COPY_NAME)
    return "${safe.ifEmpty { "schema" }}.json"
}

/**
 * The folder of the copies that Open Schema makes of bundled and downloaded schemas (ADR 0200), by default
 * `~/.sluide/schema-copies`: the app owns it, a copy of the same name is replaced without asking. The copies open
 * read-only ([SchemaCopyExtension]).
 */
class SchemaCopies(
    folder: Path,
) {
    /** The folder of the copies. */
    val folder: Path = folder.toAbsolutePath().normalize()

    private val names = ConcurrentHashMap<Path, String>()

    /** Writes [text] as the copy of the schema called [name] and returns its path. Off the FX thread; throws IOException. */
    internal fun write(
        name: String,
        text: String,
    ): Path {
        Files.createDirectories(folder)
        val path = folder.resolve(schemaCopyName(name))
        writeAtomically(path, text)
        names[path] = name
        return path
    }

    /** Whether [file] lies in the folder of the copies. */
    fun holds(file: Path): Boolean = file.toAbsolutePath().normalize().startsWith(folder)

    /** The schema name to show for the copy [file]: the one it was written for, else its file name. */
    fun nameOf(file: Path): String =
        file.toAbsolutePath().normalize().let { names[it] ?: it.fileName.toString().removeSuffix(".json") }

    companion object {
        /** The folder in the user's home. */
        fun default(): SchemaCopies = SchemaCopies(Path.of(System.getProperty("user.home"), ".sluide", "schema-copies"))
    }
}
