package dev.sluide.cargo.versions

import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * The real [IndexFetch]: a GET with `java.net.http.HttpClient` and the header `User-Agent: Thoreau`. [timeout] bounds
 * the connect, the wait for the answer's headers and the reading of the body; a redirect is followed (at most three
 * times) only to a scheme in [redirectSchemes], so never from HTTPS to plain HTTP.
 */
class HttpIndexFetch(
    private val timeout: Duration = 10.seconds,
    private val redirectSchemes: Set<String> = setOf("https"),
) : IndexFetch {
    override fun fetch(uri: URI): IndexResponse {
        val client =
            HttpClient
                .newBuilder()
                .followRedirects(
                    HttpClient.Redirect.NEVER,
                ).connectTimeout(timeout.toJavaDuration())
                .build()
        try {
            var target = uri
            var hops = 0
            while (true) {
                val response = send(client, target)
                val next =
                    if (response.statusCode() in REDIRECTS && hops < MAX_REDIRECTS) {
                        redirectTarget(target, response.headers().firstValue("Location").orElse(null), redirectSchemes)
                    } else {
                        null
                    }
                if (next == null) return answer(client, response)
                response.body().close()
                target = next
                hops++
            }
        } catch (e: IOException) {
            client.shutdownNow()
            throw e
        }
    }

    private fun send(
        client: HttpClient,
        uri: URI,
    ): HttpResponse<InputStream> {
        val request =
            HttpRequest
                .newBuilder(uri)
                .header("User-Agent", "Thoreau")
                .timeout(timeout.toJavaDuration())
                .GET()
                .build()
        return try {
            client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("interrupted", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("bad request", e)
        }
    }

    /** The answer; its body is closed after [timeout] at the latest, so a stalled server frees the reader. */
    private fun answer(
        client: HttpClient,
        response: HttpResponse<InputStream>,
    ): IndexResponse {
        val body = response.body()
        CompletableFuture.runAsync(
            { body.close() },
            CompletableFuture.delayedExecutor(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS),
        )
        return IndexResponse(response.statusCode(), body) { client.shutdownNow() }
    }

    private companion object {
        const val MAX_REDIRECTS = 3
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}

/** Where a redirect to [location] from [from] goes, or null when there is none or its scheme is not in [schemes]. */
internal fun redirectTarget(
    from: URI,
    location: String?,
    schemes: Set<String>,
): URI? {
    if (location.isNullOrBlank()) return null
    val target =
        try {
            from.resolve(location.trim())
        } catch (e: IllegalArgumentException) {
            return null
        }
    return target.takeIf { it.scheme.lowercase(Locale.ROOT) in schemes && it.host != null }
}
