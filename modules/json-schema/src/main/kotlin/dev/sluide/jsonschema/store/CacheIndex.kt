package dev.sluide.jsonschema.store

import tools.jackson.databind.JsonNode
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/** One downloaded file: [url] is normalized, [file] the name below `files/`, [root] whether a user asked for it. */
internal data class CacheEntry(
    val url: String,
    val file: String,
    val fetched: String,
    val sha256: String,
    val bytes: Long,
    val root: Boolean,
)

/** A file fetched into a staging folder, not in the cache yet. */
internal class StagedFile(
    val entry: CacheEntry,
    val path: Path,
)

/**
 * The cache folder of downloaded schemas: `index.json` (URL → file, fetch time, sha256) and `files/<sha256>.json`.
 * Safe for concurrent use: readers work on an immutable snapshot, a commit moves its files in first and replaces the
 * index in one atomic step, so a reader sees the old index or the new one, never half of it.
 */
internal class CacheIndex(
    private val dir: Path,
) {
    private val writeLock = Any()
    private val indexFile = dir.resolve(INDEX)
    private val filesDir = dir.resolve(FILES)
    private val mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build()

    @Volatile
    private var loaded: Map<String, CacheEntry>? = null

    /** Counts the successful commits: what was cached before a change is stale after it. */
    val generation: Long get() = commits

    @Volatile
    private var commits = 0L

    /** The index as it is now; never partly written. */
    fun snapshot(): Map<String, CacheEntry> =
        loaded ?: synchronized(writeLock) { loaded ?: read().also { loaded = it } }

    /** Whether [url] is cached and its file is there (a cheap check, the content is not read). */
    fun has(url: String): Boolean = snapshot()[url]?.let { Files.exists(filesDir.resolve(it.file)) } == true

    /** The checked text of the cached [url], or null. */
    fun readText(url: String): String? {
        val entry = snapshot()[url] ?: return null
        return readChecked(entry) ?: synchronized(writeLock) {
            // A commit of another store on this folder may have replaced the file: look at the index on disk once.
            read().also { loaded = it }[url]?.let(::readChecked)
        }
    }

    /** Moves the staged files into the cache and replaces the index in one step; throws [IOException]. */
    fun commit(staged: List<StagedFile>) {
        synchronized(writeLock) {
            val before = read()
            val created = mutableListOf<Path>()
            val tmp = dir.resolve("$INDEX.${UUID.randomUUID()}.tmp")
            try {
                Files.createDirectories(filesDir)
                for (file in staged) {
                    val target = filesDir.resolve(file.entry.file)
                    if (Files.exists(target)) continue
                    move(file.path, target)
                    created.add(target)
                }
                val merged = before.toMutableMap()
                for (file in staged) {
                    val old = merged[file.entry.url]
                    val rootBefore = old?.root ?: false
                    merged[file.entry.url] = file.entry.copy(root = file.entry.root || rootBefore)
                }
                Files.writeString(tmp, mapper.writeValueAsString(toJson(merged.values)))
                move(tmp, indexFile)
                loaded = merged
                commits++
                removeReplaced(before, merged)
            } catch (e: IOException) {
                created.forEach { Files.deleteIfExists(it) }
                Files.deleteIfExists(tmp)
                throw e
            }
        }
    }

    private fun readChecked(entry: CacheEntry): String? {
        val bytes =
            try {
                Files.readAllBytes(filesDir.resolve(entry.file))
            } catch (_: NoSuchFileException) {
                return null
            } catch (_: IOException) {
                return null
            }
        return if (sha256(bytes) == entry.sha256) bytes.decodeToString() else null
    }

    private fun read(): Map<String, CacheEntry> {
        val root =
            try {
                mapper.readTree(Files.readString(indexFile))
            } catch (_: IOException) {
                return emptyMap()
            } catch (_: RuntimeException) {
                return emptyMap()
            }
        val entries = root.get("entries")?.takeIf { it.isArray } ?: return emptyMap()
        return buildMap {
            for (node in entries.values()) {
                val entry = entryOf(node) ?: continue
                put(entry.url, entry)
            }
        }
    }

    private fun entryOf(node: JsonNode): CacheEntry? {
        val file = node.string("file") ?: return null
        // Only names this class makes: an index entry can never point out of the folder.
        if (!FILE_NAME.matches(file)) return null
        return CacheEntry(
            url = node.string("url") ?: return null,
            file = file,
            fetched = node.string("fetched") ?: return null,
            sha256 = node.string("sha256") ?: return null,
            bytes = node.get("bytes")?.takeIf { it.isNumber }?.asLong() ?: return null,
            root = node.get("root")?.takeIf { it.isBoolean }?.booleanValue() ?: return null,
        )
    }

    private fun JsonNode.string(name: String): String? = get(name)?.takeIf { it.isString }?.stringValue()

    private fun toJson(entries: Collection<CacheEntry>): Map<String, Any> =
        mapOf(
            "version" to 1,
            "entries" to
                entries.sortedBy { it.url }.map {
                    mapOf(
                        "url" to it.url,
                        "file" to it.file,
                        "fetched" to it.fetched,
                        "sha256" to it.sha256,
                        "bytes" to it.bytes,
                        "root" to it.root,
                    )
                },
        )

    /** Files only the old index used; best effort, a reader that still holds one gets null and asks again. */
    private fun removeReplaced(
        before: Map<String, CacheEntry>,
        after: Map<String, CacheEntry>,
    ) {
        val kept = after.values.map { it.file }.toSet()
        before.values.map { it.file }.filter { it !in kept }.forEach {
            try {
                Files.deleteIfExists(filesDir.resolve(it))
            } catch (_: IOException) {
                // Left behind; the next replacement of that name tries again.
            }
        }
    }

    private fun move(
        from: Path,
        to: Path,
    ) {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val INDEX = "index.json"
        const val FILES = "files"
        private val FILE_NAME = Regex("^[0-9a-f]{64}\\.json$")

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
