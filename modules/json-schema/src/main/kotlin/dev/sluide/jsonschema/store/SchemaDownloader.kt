package dev.sluide.jsonschema.store

import dev.sluide.jsonschema.bundle.Bundle
import dev.sluide.jsonschema.bundle.SchemaRefs
import dev.sluide.jsonschema.match.SchemaUris
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URISyntaxException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The only code of the module that reaches the network (ADR 0200): fetches one schema and the remote `$ref`s it
 * needs, over https only, with the [limits], into a staging folder, and hands the files to the [index] in one commit.
 * What a [Failure] says names the host and nothing else: addresses can carry credentials (`docs/safety.md`).
 */
internal class SchemaDownloader(
    private val cacheDir: Path,
    private val clientFactory: () -> HttpClient,
    private val limits: DownloadLimits,
    private val bundle: Bundle,
    private val index: CacheIndex,
    private val now: () -> Instant = Instant::now,
) {
    /** Why a download failed, in words for the user; [host] is the host it concerns, if any. */
    class Failure(
        val text: String,
        val host: String? = null,
    ) : Exception(text)

    /**
     * Fetches [rootUrl] and its closure into the cache and returns how many files that was. With [refetch], refs
     * already in the cache are fetched again (an update); without, they are reused. Throws [Failure]; then the cache
     * is as it was.
     */
    fun fetch(
        rootUrl: String,
        refetch: Boolean,
        cancelled: () -> Boolean,
    ): Int {
        val root = checkedRoot(rootUrl)
        val staging = createStaging()
        val client = clientFactory()
        try {
            val staged = LinkedHashMap<String, StagedFile>()
            val queue = ArrayDeque(listOf(root))
            val queued = mutableSetOf(root)
            while (queue.isNotEmpty()) {
                if (cancelled()) throw Failure(CANCELLED)
                if (staged.size >= limits.maxFiles) {
                    throw Failure(
                        "The schema needs more than ${limits.maxFiles} files (from ${hostOf(root)}).",
                        hostOf(root),
                    )
                }
                val url = queue.removeFirst()
                val file = fetchFile(client, url, staging.resolve("${staged.size}.part"), cancelled)
                val text = file.bytes
                val refs =
                    try {
                        SchemaRefs.scan(JsonMapper().readTree(text), url).refs
                    } catch (_: RuntimeException) {
                        throw Failure("A file from ${hostOf(url)} is not valid JSON.", hostOf(url))
                    }
                for (ref in refs) enqueue(ref, queue, queued, refetch)
                val sha = CacheIndex.sha256(text)
                val entry = CacheEntry(url, "$sha.json", now().toString(), sha, text.size.toLong(), url == root)
                staged[url] = StagedFile(entry, file.path)
            }
            try {
                index.commit(staged.values.toList())
            } catch (_: IOException) {
                throw Failure("The downloaded schema from ${hostOf(root)} could not be saved.", hostOf(root))
            }
            return staged.size
        } finally {
            client.shutdownNow()
            client.close()
            staging.toFile().deleteRecursively()
        }
    }

    private fun checkedRoot(rootUrl: String): String {
        val address = rootUrl.substringBefore('#').trim()
        // Null for no host, credentials, a scheme other than http(s) or text that is no address.
        val normalized = SchemaUris.normalize(address) ?: throw Failure("This address is not allowed for a download.")
        val uri = URI(address)
        if (uri.scheme !=
            "https"
        ) {
            throw Failure("Schemas are only downloaded over https (${uri.host} is not).", uri.host)
        }
        return normalized
    }

    private fun createStaging(): Path {
        try {
            Files.createDirectories(cacheDir)
            return Files.createTempDirectory(cacheDir, "staging-")
        } catch (_: IOException) {
            throw Failure("The folder for downloaded schemas could not be used.")
        }
    }

    private fun enqueue(
        ref: String,
        queue: ArrayDeque<String>,
        queued: MutableSet<String>,
        refetch: Boolean,
    ) {
        // Null for a scheme other than http(s), a missing host, credentials and text that is no address: not fetched.
        val normalized = SchemaUris.normalize(ref) ?: return
        if (normalized in queued || bundle.schemaFor(normalized) != null) return
        if (!refetch && normalized in index.snapshot()) return
        if (ref.trim().startsWith("http:", ignoreCase = true)) {
            val host = hostOf(normalized)
            throw Failure("The schema refers to $host over plain http, which is not downloaded.", host)
        }
        queue.addLast(normalized)
        queued += normalized
    }

    private class Fetched(
        val path: Path,
        val bytes: ByteArray,
    )

    private fun fetchFile(
        client: HttpClient,
        url: String,
        target: Path,
        cancelled: () -> Boolean,
    ): Fetched {
        var current = url
        // One budget for the file, its redirects included.
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(limits.timeoutMillis)
        repeat(MAX_REDIRECTS + 1) {
            val uri = URI(current)
            val host = hostOf(current)
            // What is left of the budget; a spent one leaves 1 ms, so that the request times out at once.
            val left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()).coerceAtLeast(1)
            val request =
                HttpRequest
                    .newBuilder(uri)
                    .timeout(Duration.ofMillis(left))
                    .header("User-Agent", "Thoreau")
                    .GET()
                    .build()
            val response = send(client, request, host)
            val status = response.statusCode()
            when {
                status in 300..399 -> {
                    response.body().close()
                    current = redirectTarget(uri, response, host)
                }

                status == 404 -> {
                    response.body().close()
                    throw Failure("$host does not have this schema (HTTP 404).", host)
                }

                status != 200 -> {
                    response.body().close()
                    throw Failure("$host answered with HTTP $status.", host)
                }

                else -> {
                    return Fetched(target, readBody(response, target, deadline, host, cancelled))
                }
            }
        }
        throw Failure("${hostOf(url)} redirected too many times.", hostOf(url))
    }

    private fun send(
        client: HttpClient,
        request: HttpRequest,
        host: String,
    ): HttpResponse<InputStream> =
        try {
            client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (_: HttpTimeoutException) {
            throw Failure(tooSlow(host), host)
        } catch (_: IOException) {
            throw Failure("Could not reach $host.", host)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw Failure(CANCELLED)
        }

    private fun redirectTarget(
        from: URI,
        response: HttpResponse<*>,
        host: String,
    ): String {
        val location = response.headers().firstValue("Location").orElse(null)
        val target = location?.let { resolve(from, it) }
        if (target == null) throw Failure("$host sent a redirect that could not be followed.", host)
        if (!target.scheme.equals("https", ignoreCase = true)) {
            throw Failure("$host redirected to an address that is not https, which is not followed.", host)
        }
        if (target.host == null || target.rawUserInfo != null) {
            throw Failure("$host redirected to an address that is not allowed.", host)
        }
        return target.toString()
    }

    private fun readBody(
        response: HttpResponse<InputStream>,
        target: Path,
        deadline: Long,
        host: String,
        cancelled: () -> Boolean,
    ): ByteArray {
        val stream = response.body()
        val declared = response.headers().firstValueAsLong("Content-Length").orElse(0)
        if (declared > limits.maxBytes) {
            stream.close()
            throw Failure(tooLarge(host), host)
        }
        val timedOut = AtomicBoolean(false)
        val remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()).coerceAtLeast(1)
        val timer =
            watchdog.schedule({
                timedOut.set(true)
                closeQuietly(stream)
            }, remaining, TimeUnit.MILLISECONDS)
        try {
            val buffer = ByteArray(CHUNK)
            val collected = java.io.ByteArrayOutputStream()
            while (true) {
                if (cancelled()) throw Failure(CANCELLED)
                val read = stream.read(buffer)
                if (read < 0) break
                if (collected.size() + read > limits.maxBytes) throw Failure(tooLarge(host), host)
                collected.write(buffer, 0, read)
            }
            val bytes = collected.toByteArray()
            Files.write(target, bytes)
            return bytes
        } catch (_: IOException) {
            throw Failure(if (timedOut.get()) tooSlow(host) else "Could not reach $host.", host)
        } finally {
            timer.cancel(false)
            closeQuietly(stream)
        }
    }

    private fun tooSlow(host: String): String {
        val ms = limits.timeoutMillis
        val time = if (ms % 1000 == 0L) "${ms / 1000} s" else "$ms ms"
        return "Downloading from $host took too long (more than $time)."
    }

    private fun tooLarge(host: String): String {
        val max = limits.maxBytes
        val size = if (max % MIB == 0L) "${max / MIB} MiB" else "$max bytes"
        return "A file from $host is larger than $size."
    }

    companion object {
        const val CANCELLED = "Download cancelled."
        private const val MAX_REDIRECTS = 5
        private const val CHUNK = 16 * 1024
        private const val MIB = 1024L * 1024

        /** The host of an address, for messages; never the path or the query. */
        fun hostOf(url: String): String = parse(url)?.host ?: "the server"

        private fun parse(text: String): URI? =
            try {
                URI(text)
            } catch (_: URISyntaxException) {
                null
            }

        private fun resolve(
            from: URI,
            location: String,
        ): URI? =
            try {
                from.resolve(location)
            } catch (_: IllegalArgumentException) {
                null
            }

        private fun closeQuietly(stream: InputStream) {
            try {
                stream.close()
            } catch (_: IOException) {
                // Closing is only to release the connection; a failure changes nothing.
            }
        }

        private val watchdog =
            Executors.newSingleThreadScheduledExecutor { task ->
                Thread(task, "schema-download-watchdog").apply { isDaemon = true }
            }
    }
}
