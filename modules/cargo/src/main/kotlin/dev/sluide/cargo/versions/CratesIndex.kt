package dev.sluide.cargo.versions

import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Reads crates' versions from crates.io's sparse index (`https://index.crates.io`). */
class CratesIndex(
    private val fetch: IndexFetch = HttpIndexFetch(),
) {
    /**
     * The index's answer for each of [crates], blocking: call it off the FX thread. At most 200 crates are asked
     * (the rest get `Failed`), 8 requests at a time; once [cancelled] is true the crates not yet asked get
     * `Failed("Cancelled")`.
     */
    fun versions(
        crates: Collection<String>,
        cancelled: () -> Boolean,
    ): Map<String, IndexAnswer> {
        val names = crates.distinct()
        val asked = names.take(MAX_CRATES)
        val answers = LinkedHashMap<String, IndexAnswer>()
        val pool =
            Executors.newFixedThreadPool(minOf(MAX_PARALLEL, maxOf(asked.size, 1))) { task ->
                Thread(task, "crates-index").apply { isDaemon = true }
            }
        try {
            val futures: List<Future<IndexAnswer>> =
                asked.map { name -> pool.submit<IndexAnswer> { if (cancelled()) CANCELLED else answer(name) } }
            asked.forEachIndexed { i, name -> answers[name] = await(futures[i]) }
        } finally {
            pool.shutdownNow()
        }
        names.drop(MAX_CRATES).forEach {
            answers[it] =
                IndexAnswer.Failed("Only the first $MAX_CRATES crates were checked")
        }
        return answers
    }

    private fun await(future: Future<IndexAnswer>): IndexAnswer =
        try {
            future.get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            CANCELLED
        } catch (e: ExecutionException) {
            UNREACHABLE
        }

    private fun answer(crate: String): IndexAnswer {
        if (!isCrateName(crate)) return IndexAnswer.Failed("Not a crate name")
        return try {
            fetch.fetch(URI("https://index.crates.io/${path(crate.lowercase(Locale.ROOT))}")).use { response ->
                when (response.status) {
                    STATUS_OK -> readVersions(crate, response)
                    STATUS_NOT_FOUND -> IndexAnswer.Unknown
                    else -> IndexAnswer.Failed("$HOST answered with HTTP status ${response.status}")
                }
            }
        } catch (e: IOException) {
            UNREACHABLE
        }
    }

    private fun readVersions(
        crate: String,
        response: IndexResponse,
    ): IndexAnswer {
        val bytes = response.body.readNBytes(MAX_BYTES + 1)
        if (bytes.size > MAX_BYTES) return IndexAnswer.Failed("$HOST sent more than 5 MiB for $crate")
        val versions =
            String(bytes, Charsets.UTF_8).lineSequence().mapNotNull(::parseLine).toList()
        return IndexAnswer.Found(versions)
    }

    private fun parseLine(line: String): IndexVersion? =
        try {
            val node = mapper.readTree(line)
            val version = node.path("vers")
            val yanked = node.path("yanked")
            if (!version.isString || (!yanked.isMissingNode && !yanked.isBoolean)) {
                null
            } else {
                IndexVersion(version.asString(), yanked.asBoolean())
            }
        } catch (e: JacksonException) {
            null
        }

    private fun path(name: String): String =
        when (name.length) {
            1 -> "1/$name"
            2 -> "2/$name"
            3 -> "3/${name[0]}/$name"
            else -> "${name.substring(0, 2)}/${name.substring(2, 4)}/$name"
        }

    private fun isCrateName(name: String): Boolean =
        name.length in 1..MAX_NAME_LENGTH &&
            name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }

    private companion object {
        const val HOST = "index.crates.io"
        const val MAX_CRATES = 200
        const val MAX_PARALLEL = 8
        const val MAX_BYTES = 5 * 1024 * 1024
        const val MAX_NAME_LENGTH = 64
        const val STATUS_OK = 200
        const val STATUS_NOT_FOUND = 404
        val CANCELLED = IndexAnswer.Failed("Cancelled")
        val UNREACHABLE = IndexAnswer.Failed("Could not reach $HOST")
        val mapper: JsonMapper = JsonMapper.builder().build()
    }
}
