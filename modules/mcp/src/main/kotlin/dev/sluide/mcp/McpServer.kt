package dev.sluide.mcp

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private val log = System.getLogger(McpServer::class.java.name)

/** The methods the server answers, the only ones its log names. */
private val METHODS = setOf<String?>("server/discover", "tools/list", "tools/call")

/**
 * The Thoreau MCP server of one project window (ADR 0220): MCP revision 2026-07-28 over Streamable HTTP, `POST /mcp`
 * on `127.0.0.1:<port>`, for the sessions [tokens] knows. [tools] is asked on every request, so it may change after
 * construction. Each request is answered on a virtual thread of its own, where the tools run.
 *
 * The constructor throws [IllegalArgumentException] when [instructions] are longer than 4,096 characters.
 */
class McpServer(
    port: Int,
    tokens: McpTokens,
    tools: () -> List<McpTool>,
    instructions: String,
) {
    private val requestedPort = port
    private val protocol =
        McpProtocol(tokens, tools, instructions, versionOf(McpServer::class.java))

    /** A started server and the executor of its requests. */
    private class Running(
        val server: HttpServer,
        val executor: ExecutorService,
    ) {
        val port: Int = server.address.port
    }

    /** `null` while stopped. Guarded by `this`. */
    private var running: Running? = null

    /**
     * Starts the thread that starts the server. The server's dispatcher thread is a daemon only if the thread starting
     * it is, so it never keeps the application from exiting. Tests slow it down.
     */
    internal var startThread: (Runnable) -> Thread = { Thread.ofPlatform().daemon().start(it) }

    /** The port the server is bound to while it runs (with 0 the one the system chose), else the one it was given. */
    val port: Int
        get() = synchronized(this) { running?.port } ?: requestedPort

    /** Binds `127.0.0.1:<port>` and serves; throws [java.net.BindException] when the port is taken. */
    @Synchronized
    fun start() {
        if (running != null) return
        // 127.0.0.1, not getLoopbackAddress(): with IPv6 preferred that is ::1, which the session's URL does not name.
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), requestedPort), 0)
        // A raw executor, as the preview server's (ADR 0060): every request is answered and its failures logged here.
        val executor = Executors.newVirtualThreadPerTaskExecutor()
        server.executor = executor
        server.createContext("/") { exchange ->
            try {
                answer(exchange)
            } catch (_: IOException) {
                // The client went away.
            } finally {
                exchange.close()
            }
        }
        // Waits for the start, so a stop() right after it cannot come first.
        startThread { server.start() }.join()
        val started = Running(server, executor)
        running = started
        log.log(System.Logger.Level.INFO, "Thoreau MCP server started on 127.0.0.1:${started.port}")
    }

    /** Stops serving at once; requests in flight may be cut. Does nothing when not running. */
    @Synchronized
    fun stop() {
        val stopping = running ?: return
        running = null
        // 0: no grace period for requests in flight; their tools are interrupted.
        stopping.server.stop(0)
        stopping.executor.shutdownNow()
        log.log(System.Logger.Level.INFO, "Thoreau MCP server on 127.0.0.1:${stopping.port} stopped")
    }

    private fun answer(exchange: HttpExchange) {
        val started = System.nanoTime()
        val response =
            try {
                respond(exchange)
            } catch (e: IOException) {
                // Only the exchange's streams throw it here (a tool's exception is its result): the client went away.
                throw e
            } catch (e: Throwable) {
                // Errors too (a tool's TODO(), a stack overflow): logged and answered here, not rethrown, so the
                // client gets an answer and the failure is logged once. The request's virtual thread ends anyway.
                log.log(System.Logger.Level.ERROR, "The Thoreau MCP server failed to answer a request", e)
                McpResponse(500, null)
            }
        send(exchange, response)
        // The method only if it is one the server knows: header values come from the client. Never headers or bodies.
        val method = exchange.requestHeaders.getFirst("Mcp-Method").takeIf { it in METHODS } ?: "other method"
        val millis = (System.nanoTime() - started) / 1_000_000
        log.log(System.Logger.Level.INFO, "MCP $method: ${response.status} in $millis ms")
    }

    private fun respond(exchange: HttpExchange): McpResponse {
        if (exchange.requestURI.path != "/mcp") return McpResponse(404, null)
        // Stateless and JSON only: no GET stream, no DELETE of a session.
        if (exchange.requestMethod != "POST") return McpResponse(405, null, mapOf("Allow" to "POST"))
        val headers = RequestHeaders(exchange.requestHeaders::getFirst)
        return when (val admission = protocol.admit(headers)) {
            is Admission.Refused -> {
                admission.response
            }

            is Admission.Admitted -> {
                protocol.handle(
                    headers,
                    readAtMost(exchange.requestBody, MAX_BODY_BYTES),
                    admission.caller,
                )
            }
        }
    }

    private fun send(
        exchange: HttpExchange,
        response: McpResponse,
    ) {
        response.headers.forEach { (name, value) -> exchange.responseHeaders[name] = value }
        val bytes = response.body?.toByteArray(Charsets.UTF_8)
        if (bytes == null) {
            // -1: no body.
            exchange.sendResponseHeaders(response.status, -1)
            return
        }
        exchange.responseHeaders["Content-Type"] = "application/json"
        exchange.sendResponseHeaders(response.status, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }
}

/**
 * The bytes of [input] if there are at most [limit], else `null`. Reads at most one byte more than [limit], whatever
 * the request's `Content-Length` says (or a chunked body does not say).
 */
internal fun readAtMost(
    input: InputStream,
    limit: Int,
): ByteArray? = input.readNBytes(limit + 1).takeIf { it.size <= limit }

/** The `Implementation-Version` of [type]'s jar (the app's version in the fat jar), else `dev`. */
internal fun versionOf(type: Class<*>): String = type.`package`.implementationVersion ?: "dev"
