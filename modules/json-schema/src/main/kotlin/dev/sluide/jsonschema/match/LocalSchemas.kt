package dev.sluide.jsonschema.match

import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** Schemas on disk that a document names by a relative path (no network, at most [MAX_BYTES]). */
internal object LocalSchemas {
    const val MAX_BYTES = 5L * 1024 * 1024
    private const val PREFIX = "file:"

    /**
     * The ref for [relative], read from the folder of [document]. Only a regular file whose real path (symlinks
     * resolved) lies inside [root], or inside the folder of [document] when there is no root, is a schema; anything
     * else, also a path that leaves that folder by `..` or by a link, gives null. Pass the project folder as [root];
     * for a file that is in no project pass null.
     */
    fun refFor(
        document: Path,
        relative: String,
        root: Path?,
    ): SchemaRef? {
        val folder = document.toAbsolutePath().parent ?: return null
        val real =
            try {
                folder.resolve(relative).normalize().toRealPath()
            } catch (_: InvalidPathException) {
                return null
            } catch (_: IOException) {
                return null
            }
        val limit =
            try {
                (root ?: folder).toRealPath()
            } catch (_: IOException) {
                return null
            }
        if (!real.startsWith(limit) || !isReadable(real)) return null
        return SchemaRef(PREFIX + real, real.fileName.toString(), null, SchemaOrigin.LOCAL_FILE)
    }

    /** The file a local ref names. */
    fun pathOf(ref: SchemaRef): Path? {
        if (!ref.id.startsWith(PREFIX)) return null
        return try {
            Path.of(ref.id.removePrefix(PREFIX))
        } catch (_: InvalidPathException) {
            null
        }
    }

    /**
     * What tells an edited file from an unchanged one in a cache key: `""` for a ref that is no local file, else the
     * modification time and the size (`none` when the path is invalid, `gone` when the file cannot be read).
     */
    fun stamp(ref: SchemaRef): String {
        if (ref.source != SchemaOrigin.LOCAL_FILE) return ""
        val path = pathOf(ref) ?: return "none"
        return try {
            "${Files.getLastModifiedTime(path).toMillis()}/${Files.size(path)}"
        } catch (_: IOException) {
            "gone"
        }
    }

    fun isReadable(path: Path): Boolean {
        if (!Files.isRegularFile(path)) return false
        return try {
            Files.size(path) <= MAX_BYTES
        } catch (_: IOException) {
            // The file vanished between the two calls.
            false
        }
    }

    /** The text of [path], null when it is not readable or has grown over the limit since. */
    fun read(path: Path): String? =
        // Looked at again at read time: a pipe swapped in since the check would block the read.
        if (!Files.isRegularFile(path)) {
            null
        } else {
            readFile(path)
        }

    private fun readFile(path: Path): String? =
        try {
            // One byte more than allowed refuses a file over the limit, also one that grew since a size check.
            val bytes = Files.newInputStream(path).use { it.readNBytes(MAX_BYTES.toInt() + 1) }
            if (bytes.size > MAX_BYTES) null else bytes.decodeToString()
        } catch (_: IOException) {
            // A folder, a missing file, a file that cannot be read.
            null
        }
}
