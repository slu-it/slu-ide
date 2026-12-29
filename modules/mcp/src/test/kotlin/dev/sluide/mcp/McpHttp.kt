package dev.sluide.mcp

import java.io.IOException
import java.net.ConnectException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** A status that says the connection was refused: nothing listens on the port. */
internal const val REFUSED = -1

/** A client for tests of a running [McpServer]: plain HTTP/1.1, headers as given. */
internal class McpHttp(
    private val port: () -> Int,
) {
    private val client =
        HttpClient
            .newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build()

    class Answer(
        val status: Int,
        val body: String,
        val headers: Map<String, List<String>>,
    )

    fun send(
        method: String = "POST",
        path: String = "/mcp",
        body: HttpRequest.BodyPublisher = HttpRequest.BodyPublishers.noBody(),
        headers: List<Pair<String, String>> = emptyList(),
    ): Answer {
        val request =
            HttpRequest
                .newBuilder(URI("http://127.0.0.1:${port()}$path"))
                .timeout(Duration.ofSeconds(30))
                .method(method, body)
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .build()
        return try {
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            Answer(response.statusCode(), response.body(), response.headers().map())
        } catch (e: IOException) {
            if (e !is ConnectException && e.cause !is ConnectException) throw e
            Answer(REFUSED, "", emptyMap())
        }
    }

    /** POSTs [body] with a bearer [token] and the protocol headers of [method] (and [name] on tools/call). */
    fun post(
        token: String,
        method: String,
        body: ByteArray,
        name: String? = null,
        extra: List<Pair<String, String>> = emptyList(),
    ): Answer =
        send(
            body = HttpRequest.BodyPublishers.ofByteArray(body),
            headers =
                listOf("Authorization" to "Bearer $token", "Content-Type" to "application/json") +
                    protocolHeaders(method, name) + extra,
        )
}
