package dev.sluide.mcp

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.JsonNode
import java.io.ByteArrayInputStream
import java.net.BindException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.http.HttpRequest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class McpServerTest {
    companion object {
        @JvmStatic
        fun unexpectedFailures() =
            listOf(IllegalStateException("tools unavailable"), Exception("checked"), NotImplementedError("not yet"))
    }

    private val tokens = McpTokens()
    private val session = McpSessionId("session")
    private val token = tokens.mint(session)
    private var tools: List<McpTool> = listOf(FakeTool("notify"))
    private val server = McpServer(0, tokens, { tools }, "Use the tools.")
    private val http = McpHttp { server.port }

    @AfterEach
    fun stopServer() = server.stop()

    private fun dispatchers() =
        Thread
            .getAllStackTraces()
            .keys
            .filter { it.name == "HTTP-Dispatcher" }
            .toSet()

    private fun listTools(withToken: String = token) = http.post(withToken, "tools/list", requestBody("tools/list"))

    private fun JsonNode.code() = this["error"]["code"].intValue()

    @Test
    fun `a started server answers on the port the system chose`() {
        server.start()

        val answer = http.post(token, "server/discover", requestBody("server/discover", id = "\"d\""))

        assertNotEquals(0, server.port)
        assertEquals(200, answer.status)
        assertEquals(listOf("application/json"), answer.headers["content-type"])
        // Tests run from class folders, whose package has no Implementation-Version: the version is "dev".
        val serverInfo = json(answer.body)["result"]["_meta"]["io.modelcontextprotocol/serverInfo"]
        assertEquals(json("""{"name":"thoreau","version":"dev"}"""), serverInfo)
    }

    @Test
    fun `starting on a taken port throws a BindException`() {
        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { taken ->
            val occupied = McpServer(taken.localPort, tokens, { tools }, "")

            assertFailsWith<BindException> { occupied.start() }
            assertEquals(taken.localPort, occupied.port)
        }
    }

    @Test
    fun `a stopped server refuses connections, and stopping again does nothing`() {
        server.start()
        val port = server.port
        assertEquals(200, listTools().status)

        server.stop()
        server.stop()

        assertEquals(REFUSED, McpHttp { port }.post(token, "tools/list", requestBody("tools/list")).status)
        assertEquals(0, server.port)
    }

    @Test
    fun `starting a running server again keeps it as it is`() {
        server.start()
        val port = server.port

        server.start()

        assertEquals(port, server.port)
        assertEquals(200, listTools().status)
    }

    @Test
    fun `the server listens on 127_0_0_1 only, not on the machine's other addresses`() {
        val other =
            NetworkInterface
                .networkInterfaces()
                .toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses().toList() }
                .firstOrNull { it is Inet4Address }
        assumeTrue(other != null, "no network address besides the loopback one")
        server.start()

        assertFailsWith<ConnectException> { Socket(other, server.port).close() }
        Socket(InetAddress.getByName("127.0.0.1"), server.port).close()
    }

    @Test
    fun `starting runs the server's dispatcher on a daemon thread before it returns`() {
        val before = dispatchers()

        server.start()

        val started = dispatchers() - before
        assertEquals(1, started.size, started.toString())
        assertTrue(started.single().isDaemon)
    }

    @Test
    fun `starting returns only once the server runs, also when its start thread is slow`() {
        server.startThread = { start ->
            Thread.ofPlatform().daemon().start {
                // Gives a start() that does not wait for this thread the time to return first.
                Thread.sleep(200)
                start.run()
            }
        }
        val before = dispatchers()

        server.start()

        assertEquals(1, (dispatchers() - before).size)
    }

    @ParameterizedTest
    @MethodSource("unexpectedFailures")
    fun `a request whose answer fails unexpectedly gets 500, and the failure is logged`(failure: Throwable) {
        val failing = McpServer(0, tokens, { throw failure }, "")
        failing.start()
        try {
            LogCapture(McpServer::class.java.name).use { log ->
                val answer = McpHttp { failing.port }.post(token, "tools/list", requestBody("tools/list"))

                assertEquals(500, answer.status)
                assertTrue(
                    Level.SEVERE to "The Thoreau MCP server failed to answer a request" in log.lines,
                    log.lines.toString(),
                )
                assertEquals(listOf(failure), log.thrown)
            }
        } finally {
            failing.stop()
        }
    }

    @Test
    fun `a tool that throws an Error gets 500, and the Error is logged`() {
        val failure = NotImplementedError("An operation is not implemented.")
        tools = listOf(FakeTool("notify", failure = failure))
        server.start()

        LogCapture(McpServer::class.java.name).use { log ->
            val answer =
                http.post(
                    token,
                    "tools/call",
                    requestBody("tools/call", params = """"name":"notify""""),
                    name = "notify",
                )

            assertEquals(500, answer.status)
            assertEquals(listOf<Throwable>(failure), log.thrown)
        }
    }

    @Test
    fun `a server can start again after it stopped`() {
        server.start()
        server.stop()

        server.start()

        assertEquals(200, listTools().status)
    }

    @Test
    fun `stopping returns at once while a tool call is still running, and interrupts it`() {
        val entered = CountDownLatch(1)
        val interrupted = CompletableFuture<Boolean>()
        tools =
            listOf(
                object : McpTool by FakeTool("wait") {
                    override fun call(
                        arguments: JsonNode,
                        caller: McpSessionId,
                    ): McpToolResult {
                        entered.countDown()
                        try {
                            // Long enough to see that stop() did not wait for it, short of pitest's time limit.
                            CountDownLatch(1).await(10, TimeUnit.SECONDS)
                        } catch (_: InterruptedException) {
                            interrupted.complete(true)
                        }
                        return McpToolResult("late")
                    }
                },
            )
        server.start()
        val call =
            CompletableFuture.supplyAsync {
                http.post(token, "tools/call", requestBody("tools/call", params = """"name":"wait""""), name = "wait")
            }
        assertTrue(entered.await(10, TimeUnit.SECONDS))

        val started = System.nanoTime()
        server.stop()

        assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(5))
        assertTrue(interrupted.get(10, TimeUnit.SECONDS))
        call.handle { _, _ -> null }.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun `a tool runs on a virtual thread of the server for the token's session`() {
        val thread = CompletableFuture<Thread>()
        val tool = FakeTool("notify")
        tools =
            listOf(
                object : McpTool by tool {
                    override fun call(
                        arguments: JsonNode,
                        caller: McpSessionId,
                    ): McpToolResult {
                        thread.complete(Thread.currentThread())
                        return tool.call(arguments, caller)
                    }
                },
            )
        server.start()

        val answer =
            http.post(
                token,
                "tools/call",
                requestBody("tools/call", params = """"name":"notify","arguments":{"m":1}"""),
                name = "notify",
            )

        assertEquals(200, answer.status)
        assertTrue(thread.get(10, TimeUnit.SECONDS).isVirtual)
        assertEquals(listOf(json("""{"m":1}""") to session), tool.calls)
    }

    @ParameterizedTest
    @ValueSource(strings = ["/other", "/", "/mcp/", "/MCP"])
    fun `a path other than mcp is not found`(path: String) {
        server.start()

        val answer =
            http.send(
                path = path,
                body = HttpRequest.BodyPublishers.ofByteArray(requestBody("tools/list")),
                headers = listOf("Authorization" to "Bearer $token") + protocolHeaders("tools/list"),
            )

        assertEquals(404, answer.status)
    }

    @ParameterizedTest
    @ValueSource(strings = ["GET", "DELETE", "PUT", "HEAD"])
    fun `a method other than POST is not allowed`(method: String) {
        server.start()

        val answer = http.send(method = method, headers = listOf("Authorization" to "Bearer $token"))

        assertEquals(405, answer.status)
        assertEquals(listOf("POST"), answer.headers["allow"])
    }

    @Test
    fun `a token revoked between two calls gets 401 on the second`() {
        server.start()
        assertEquals(200, listTools().status)

        tokens.revoke(session)
        val answer = listTools()

        assertEquals(401, answer.status)
        assertEquals(listOf("Bearer"), answer.headers["www-authenticate"])
        assertFalse(token in answer.body)
    }

    @Test
    fun `a body of exactly 2 MiB is read and one of 2 MiB and a byte is refused with 413`() {
        server.start()
        val limit = ByteArray(MAX_BODY_BYTES) { ' '.code.toByte() }

        val read = http.post(token, "tools/list", limit)
        val tooLarge = http.post(token, "tools/list", limit + ' '.code.toByte())

        // Only spaces: read whole, it is no JSON value.
        assertEquals(400, read.status)
        assertEquals(-32700, json(read.body).code())
        assertEquals(413, tooLarge.status)
    }

    @Test
    fun `a client that leaves in the middle of its body is not logged as a failure`() {
        server.start()

        LogCapture(McpServer::class.java.name).use { log ->
            Socket(InetAddress.getByName("127.0.0.1"), server.port).use { socket ->
                val head =
                    "POST /mcp HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer $token\r\n" +
                        "Content-Type: application/json\r\nMcp-Method: tools/list\r\n" +
                        "MCP-Protocol-Version: $PROTOCOL_VERSION\r\nContent-Length: 100\r\n\r\n"
                socket.getOutputStream().write((head + "{\"jsonrpc\"").toByteArray())
                socket.shutdownOutput()
                // The signal for the check below: the server closes the connection once it is done with the request
                // (a later request's line is none: it was logged before this one's failure once).
                socket.soTimeout = 10_000
                socket.getInputStream().readAllBytes()
            }

            assertFalse(log.lines.any { it.first == Level.SEVERE }, log.lines.toString())
            assertEquals(200, listTools().status)
        }
    }

    @Test
    fun `a chunked body without Content-Length over the limit is refused with 413`() {
        server.start()
        val body = ByteArray(MAX_BODY_BYTES + 1) { ' '.code.toByte() }

        val answer =
            http.send(
                body = HttpRequest.BodyPublishers.ofInputStream { ByteArrayInputStream(body) },
                headers = listOf("Authorization" to "Bearer $token") + protocolHeaders("tools/list"),
            )

        assertEquals(413, answer.status)
    }

    @Test
    fun `a notification is accepted with 202 and no body`() {
        server.start()

        val answer = http.post(token, "notifications/cancelled", requestBody("notifications/cancelled", id = null))

        assertEquals(202, answer.status)
        assertEquals("", answer.body)
    }

    /** Waits for [count] lines: the server logs a request's line after it answered, so the answer can arrive first. */
    private fun LogCapture.awaitLines(count: Int): List<String> {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (messages().size < count) {
            check(System.nanoTime() < deadline) { "fewer than $count lines: ${messages()}" }
            Thread.sleep(1)
        }
        return messages()
    }

    @Test
    fun `the log names the method and status of a request, never its token, headers or body`() {
        server.start()

        LogCapture(McpServer::class.java.name).use { log ->
            val before = System.nanoTime()
            val answer =
                http.post(
                    token,
                    "tools/call",
                    requestBody("tools/call", params = """"name":"notify","arguments":{"m":"body-secret"}"""),
                    name = "notify",
                )
            val callLine = log.awaitLines(1).single()
            // Measured once the line is there, so it spans all the time the server measured.
            val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before)
            assertEquals(200, answer.status)
            http.post("wrong-token", "tools/list", requestBody("tools/list"))
            log.awaitLines(2)
            http.post(token, "secret-method", requestBody("secret-method"))
            log.awaitLines(3)
            http.send(path = "/other")
            val lines = log.awaitLines(4)

            val duration = Regex("MCP tools/call: 200 in (\\d+) ms").matchEntire(callLine)?.groupValues?.get(1)
            assertTrue(duration != null && duration.toLong() <= millis, "$callLine, at most $millis ms")
            assertEquals(
                listOf("MCP tools/list: 401", "MCP other method: 404", "MCP other method: 404"),
                lines.drop(1).map { it.substringBefore(" in ") },
            )
            listOf(token, "wrong-token", "body-secret", "secret-method", "Bearer").forEach { secret ->
                assertFalse(lines.any { secret in it }, "$secret in $lines")
            }
        }
    }

    @Test
    fun `starting and stopping are logged with the address`() {
        LogCapture(McpServer::class.java.name).use { log ->
            server.start()
            val port = server.port
            server.stop()

            assertEquals(
                listOf(
                    "Thoreau MCP server started on 127.0.0.1:$port",
                    "Thoreau MCP server on 127.0.0.1:$port stopped",
                ),
                log.messages(),
            )
        }
    }
}
