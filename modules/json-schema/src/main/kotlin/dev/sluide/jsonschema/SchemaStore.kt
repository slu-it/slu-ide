package dev.sluide.jsonschema

import dev.sluide.jsonschema.bundle.Bundle
import dev.sluide.jsonschema.bundle.SchemaTexts
import dev.sluide.jsonschema.match.LocalSchemas
import dev.sluide.jsonschema.match.SchemaUris
import dev.sluide.jsonschema.store.CacheIndex
import dev.sluide.jsonschema.store.DownloadLimits
import dev.sluide.jsonschema.store.SchemaDownloader
import dev.sluide.jsonschema.validate.SchemaCompiler
import dev.sluide.jsonschema.walk.IndexCache
import java.net.http.HttpClient
import java.nio.file.Path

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

    /**
     * Counts the successful commits to the cache (a download or an update): a compiled schema or an index built from
     * what was cached before is stale once this changes. Not a lock: read it before the text it guards.
     */
    internal val generation: Long get() = index.generation

    /** The compiled schemas of this store; they capture it, so they live and die with it. */
    internal val compiler = SchemaCompiler()

    /** The schema indexes of completion and hover; they capture it, so they live and die with it. */
    internal val indexes = IndexCache()

    /** Whether the text of [ref] can be read now: bundled, cached, or a readable local file. */
    fun isAvailable(ref: SchemaRef): Boolean =
        when (ref.source) {
            SchemaOrigin.BUNDLED -> {
                bundle.holds(ref.url ?: ref.id)
            }

            SchemaOrigin.LOCAL_FILE -> {
                LocalSchemas.pathOf(ref)?.let(LocalSchemas::isReadable) == true
            }

            SchemaOrigin.DOWNLOADED, SchemaOrigin.NOT_AVAILABLE -> {
                ref.url?.let(SchemaUris::normalize)?.let(index::has) == true
            }
        }

    /** The text of [ref], or null when it is not available. Off the FX thread. */
    fun text(ref: SchemaRef): String? =
        when (ref.source) {
            SchemaOrigin.LOCAL_FILE -> LocalSchemas.pathOf(ref)?.let(LocalSchemas::read)
            else -> texts.read(ref.url ?: ref.id)
        }

    /** The file of a [SchemaOrigin.LOCAL_FILE] ref, null for any other ref or an invalid path. */
    fun localFile(ref: SchemaRef): Path? = if (ref.source == SchemaOrigin.LOCAL_FILE) LocalSchemas.pathOf(ref) else null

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
            DownloadResult(false, failure.text)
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
            // A stop is seen by the fetch itself: it fails as cancelled before it asks for anything.
            try {
                files += downloader.fetch(url, refetch = true, cancelled)
                updated++
            } catch (failure: SchemaDownloader.Failure) {
                if (cancelled()) return cancelledUpdate(updated, roots.size, files)
                failedHosts += failure.host ?: SchemaDownloader.hostOf(url)
            }
        }
        if (failedHosts.isEmpty()) {
            return DownloadResult(
                true,
                "Updated $updated downloaded ${if (updated == 1) "schema" else "schemas"}.",
                files,
            )
        }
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

    private companion object {
        // The JDK client follows no redirect unless told to: the downloader follows them itself, https only.
        fun defaultClient(): HttpClient = HttpClient.newHttpClient()
    }
}
