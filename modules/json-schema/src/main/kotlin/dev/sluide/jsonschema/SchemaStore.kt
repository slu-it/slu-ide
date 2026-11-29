package dev.sluide.jsonschema

import dev.sluide.jsonschema.bundle.Bundle
import dev.sluide.jsonschema.bundle.SchemaTexts
import dev.sluide.jsonschema.store.CacheIndex
import dev.sluide.jsonschema.store.DownloadLimits
import dev.sluide.jsonschema.store.SchemaDownloader
import java.net.http.HttpClient
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.time.Duration

/**
 * The text of schemas: the bundled ones, the cache under [cacheDir] and the one network entry point, [download]
 * (ADR 0200). Thread-safe: reads work on an immutable index snapshot, downloads stage their files and replace the
 * index in one atomic step.
 */
class SchemaStore internal constructor(
    cacheDir: Path,
    clientFactory: () -> HttpClient,
    limits: DownloadLimits,
    private val bundle: Bundle,
) {
    constructor(cacheDir: Path) : this(cacheDir, ::defaultClient, DownloadLimits(), Bundle.default)

    private val index = CacheIndex(cacheDir)
    private val downloader = SchemaDownloader(cacheDir, clientFactory, limits, bundle, index)

    internal val texts = SchemaTexts(bundle, index)

    /** Whether the text of [ref] can be read now: bundled, cached, or a readable local file. */
    fun isAvailable(ref: SchemaRef): Boolean =
        when (ref.source) {
            SchemaOrigin.BUNDLED -> bundle.holds(ref.url ?: ref.id)
            SchemaOrigin.LOCAL_FILE -> localPath(ref)?.let(::isReadableLocal) == true
            SchemaOrigin.DOWNLOADED, SchemaOrigin.NOT_AVAILABLE -> text(ref) != null
        }

    /** The text of [ref], or null when it is not available. Off the FX thread. */
    internal fun text(ref: SchemaRef): String? =
        when (ref.source) {
            SchemaOrigin.LOCAL_FILE -> localPath(ref)?.let(::readLocal)
            else -> texts.read(ref.url ?: ref.id)
        }

    /**
     * The only place that reaches the network (ADR 0200), called from a click only: fetches the schema of [ref] and
     * the remote `$ref`s it needs, https only, 10 s and 5 MiB per file, at most 50 files, into the cache; on any
     * failure nothing is kept. The message names the host, never the address.
     */
    fun download(
        ref: SchemaRef,
        cancelled: () -> Boolean,
    ): DownloadResult {
        val url = ref.url ?: return DownloadResult(false, "This schema has no address to download from.")
        return try {
            val files = downloader.fetch(url, refetch = false, cancelled)
            val noun = if (files == 1) "file" else "files"
            DownloadResult(true, "Downloaded the schema from ${SchemaDownloader.hostOf(url)} ($files $noun).", files)
        } catch (failure: SchemaDownloader.Failure) {
            DownloadResult(false, failure.message.orEmpty())
        }
    }

    /**
     * Fetches every schema the user downloaded, with its closure, again (a click only). A schema that cannot be
     * fetched keeps its old files.
     */
    fun updateAll(cancelled: () -> Boolean): DownloadResult {
        val roots =
            index
                .snapshot()
                .values
                .filter { it.root }
                .map { it.url }
                .sorted()
        if (roots.isEmpty()) return DownloadResult(true, "There are no downloaded schemas to update.")
        var updated = 0
        var files = 0
        val failedHosts = linkedSetOf<String>()
        for (url in roots) {
            if (cancelled()) return cancelledUpdate(updated, roots.size, files)
            try {
                files += downloader.fetch(url, refetch = true, cancelled)
                updated++
            } catch (failure: SchemaDownloader.Failure) {
                if (cancelled()) return cancelledUpdate(updated, roots.size, files)
                failedHosts += failure.host ?: SchemaDownloader.hostOf(url)
            }
        }
        if (failedHosts.isEmpty()) return DownloadResult(true, "Updated $updated downloaded schemas.", files)
        val message =
            "Updated $updated of ${roots.size} downloaded schemas. The old files are kept for those that could not " +
                "be fetched from ${failedHosts.joinToString(", ")}."
        return DownloadResult(false, message, files)
    }

    private fun cancelledUpdate(
        updated: Int,
        total: Int,
        files: Int,
    ) = DownloadResult(false, "Update cancelled after $updated of $total downloaded schemas.", files)

    private fun localPath(ref: SchemaRef): Path? {
        if (!ref.id.startsWith(FILE_PREFIX)) return null
        return try {
            Path.of(ref.id.removePrefix(FILE_PREFIX))
        } catch (_: InvalidPathException) {
            null
        }
    }

    private fun isReadableLocal(path: Path): Boolean =
        Files.isRegularFile(path) && runCatching { Files.size(path) <= MAX_LOCAL_BYTES }.getOrDefault(false)

    private fun readLocal(path: Path): String? {
        if (!isReadableLocal(path)) return null
        return try {
            // Read one byte more than allowed: a file that grew since the size check is refused too.
            val bytes = Files.newInputStream(path).use { it.readNBytes(MAX_LOCAL_BYTES.toInt() + 1) }
            if (bytes.size > MAX_LOCAL_BYTES) null else bytes.decodeToString()
        } catch (_: java.io.IOException) {
            null
        }
    }

    private companion object {
        const val FILE_PREFIX = "file:"
        const val MAX_LOCAL_BYTES = 5L * 1024 * 1024

        fun defaultClient(): HttpClient =
            HttpClient
                .newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10))
                .build()
    }
}
