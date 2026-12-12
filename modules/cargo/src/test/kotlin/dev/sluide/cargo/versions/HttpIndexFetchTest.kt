package dev.sluide.cargo.versions

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class HttpIndexFetchTest {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val userAgents = CopyOnWriteArrayList<String?>()
    private val methods = CopyOnWriteArrayList<String>()
    private val hold = CountDownLatch(1)

    private fun uri(path: String) = URI("http://127.0.0.1:${server.address.port}$path")

    private fun serve(
        path: String,
        handler: (HttpExchange) -> Unit,
    ) {
        server.createContext(path) { exchange ->
            userAgents += exchange.requestHeaders.getFirst("User-Agent")
            methods += exchange.requestMethod
            exchange.use(handler)
        }
    }

    private fun HttpExchange.reply(
        status: Int,
        body: String = "",
    ) {
        val bytes = body.toByteArray()
        sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) responseBody.write(bytes)
    }

    private fun startServer() = server.start()

    @AfterEach
    fun stop() {
        hold.countDown()
        server.stop(0)
    }

    @Test
    fun `sends a GET as Thoreau and returns the status and the body`() {
        serve("/ok") { it.reply(200, "hello") }
        startServer()
        HttpIndexFetch().fetch(uri("/ok")).use {
            assertEquals(200, it.status)
            assertEquals("hello", String(it.body.readAllBytes()))
        }
        assertEquals(listOf("Thoreau"), userAgents)
        assertEquals(listOf("GET"), methods)
    }

    @Test
    fun `returns a 404 as a status`() {
        serve("/gone") { it.reply(404) }
        startServer()
        HttpIndexFetch().fetch(uri("/gone")).use { assertEquals(404, it.status) }
    }

    @Test
    fun `fails when no answer comes within the timeout`() {
        serve("/slow") {
            hold.await(10, TimeUnit.SECONDS)
            it.reply(200, "late")
        }
        startServer()
        assertThrows(IOException::class.java) { HttpIndexFetch(timeout = 300.milliseconds).fetch(uri("/slow")) }
    }

    @Test
    fun `cuts a body that stalls after the timeout`() {
        serve("/stall") {
            it.sendResponseHeaders(200, 0)
            it.responseBody.write("partial".toByteArray())
            it.responseBody.flush()
            hold.await(10, TimeUnit.SECONDS)
        }
        startServer()
        val started = System.nanoTime()
        val response = HttpIndexFetch(timeout = 500.milliseconds).fetch(uri("/stall"))
        assertThrows(IOException::class.java) { response.use { it.body.readAllBytes() } }
        assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(8))
    }

    @Test
    fun `does not follow a redirect to a scheme it does not allow`() {
        serve("/moved") {
            it.responseHeaders.add("Location", "http://127.0.0.1:${server.address.port}/ok")
            it.reply(302)
        }
        serve("/ok") { it.reply(200, "hello") }
        startServer()
        HttpIndexFetch().fetch(uri("/moved")).use { assertEquals(302, it.status) }
        assertEquals(1, methods.size)
    }

    @Test
    fun `follows a redirect to an allowed scheme`() {
        serve("/moved") {
            it.responseHeaders.add("Location", "/ok")
            it.reply(301)
        }
        serve("/ok") { it.reply(200, "hello") }
        startServer()
        HttpIndexFetch(redirectSchemes = setOf("http")).fetch(uri("/moved")).use {
            assertEquals(200, it.status)
            assertEquals("hello", String(it.body.readAllBytes()))
        }
        assertEquals(listOf("Thoreau", "Thoreau"), userAgents)
    }

    @Test
    fun `gives up on a redirect loop`() {
        serve("/loop") {
            it.responseHeaders.add("Location", "/loop")
            it.reply(302)
        }
        startServer()
        HttpIndexFetch(redirectSchemes = setOf("http")).fetch(uri("/loop")).use { assertEquals(302, it.status) }
        assertEquals(4, methods.size)
    }

    @Test
    fun `fails when nothing listens`() {
        val port = server.address.port
        server.stop(0)
        assertThrows(
            IOException::class.java,
        ) { HttpIndexFetch(timeout = 2.seconds).fetch(URI("http://127.0.0.1:$port/x")) }
    }

    @Test
    fun `does not follow a Location header of an answer that is no redirect`() {
        serve("/ok") {
            it.responseHeaders.add("Location", "/other")
            it.reply(200, "mine")
        }
        serve("/other") { it.reply(200, "other") }
        startServer()
        HttpIndexFetch(redirectSchemes = setOf("http")).fetch(uri("/ok")).use {
            assertEquals("mine", String(it.body.readAllBytes()))
        }
        assertEquals(1, methods.size)
    }

    @Test
    fun `follows each of the redirect statuses`() {
        listOf(301, 302, 303, 307, 308).forEach { status ->
            serve("/m$status") {
                it.responseHeaders.add("Location", "/ok")
                it.reply(status)
            }
        }
        serve("/ok") { it.reply(200, "hello") }
        startServer()
        listOf(301, 302, 303, 307, 308).forEach { status ->
            HttpIndexFetch(
                redirectSchemes = setOf("http"),
            ).fetch(uri("/m$status")).use { assertEquals(200, it.status, "$status") }
        }
    }

    @Test
    fun `follows up to three redirects`() {
        serve("/r0") {
            it.responseHeaders.add("Location", "/r1")
            it.reply(302)
        }
        serve("/r1") {
            it.responseHeaders.add("Location", "/r2")
            it.reply(302)
        }
        serve("/r2") {
            it.responseHeaders.add("Location", "/ok")
            it.reply(302)
        }
        serve("/ok") { it.reply(200, "hello") }
        startServer()
        HttpIndexFetch(redirectSchemes = setOf("http")).fetch(uri("/r0")).use { assertEquals(200, it.status) }
    }

    @Test
    fun `releases the client's threads when the response is closed`() {
        serve("/ok") { it.reply(200, "hello") }
        startServer()
        HttpIndexFetch().fetch(uri("/ok")).use { it.body.readAllBytes() }
        awaitNoClientThreads()
    }

    @Test
    fun `releases the client's threads when the request fails`() {
        val port = server.address.port
        server.stop(0)
        assertThrows(
            IOException::class.java,
        ) { HttpIndexFetch(timeout = 2.seconds).fetch(URI("http://127.0.0.1:$port/x")) }
        awaitNoClientThreads()
    }

    private fun awaitNoClientThreads() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (clientThreads() > 0 && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(0, clientThreads())
    }

    private fun clientThreads() =
        Thread.getAllStackTraces().keys.count {
            it.name.startsWith("HttpClient-") &&
                it.isAlive
        }

    @Test
    fun `fails and keeps the interrupt when the caller is interrupted while waiting`() {
        val waiting = CountDownLatch(1)
        serve("/slow") {
            waiting.countDown()
            hold.await(10, TimeUnit.SECONDS)
            it.reply(200, "late")
        }
        startServer()
        var failure: Throwable? = null
        var interrupted = false
        val caller =
            thread {
                try {
                    HttpIndexFetch(timeout = 20.seconds).fetch(uri("/slow"))
                } catch (e: IOException) {
                    failure = e
                }
                interrupted = Thread.currentThread().isInterrupted
            }
        assertTrue(waiting.await(10, TimeUnit.SECONDS))
        caller.interrupt()
        caller.join(10_000)
        assertTrue(failure is IOException)
        assertTrue(interrupted)
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
        "HTTPS://static.crates.io/x, https://static.crates.io/x",
        "Https://static.crates.io/x, https://static.crates.io/x",
    )
    fun `reads the scheme of a location in any case`(
        location: String,
        expected: String,
    ) {
        assertEquals(
            URI(expected).host,
            redirectTarget(URI("https://index.crates.io/1/x"), location, setOf("https"))?.host,
        )
    }

    @ParameterizedTest
    @CsvSource("https:///x", "https:x", "https:")
    fun `refuses a location without a host`(location: String) {
        assertNull(redirectTarget(URI("https://index.crates.io/1/x"), location, setOf("https")))
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
        "/other, https://index.crates.io/other",
        "other, https://index.crates.io/1/other",
        "https://static.crates.io/x, https://static.crates.io/x",
        "//static.crates.io/x, https://static.crates.io/x",
    )
    fun `resolves a location against the request`(
        location: String,
        expected: String,
    ) {
        assertEquals(URI(expected), redirectTarget(URI("https://index.crates.io/1/x"), location, setOf("https")))
    }

    @ParameterizedTest
    @CsvSource(
        "http://index.crates.io/x",
        "ftp://index.crates.io/x",
        "file:///etc/passwd",
        "'  '",
        "http://[bad",
        "' https://x/ y'",
    )
    fun `refuses a location it cannot or may not follow`(location: String) {
        assertNull(redirectTarget(URI("https://index.crates.io/1/x"), location, setOf("https")))
    }

    @Test
    fun `refuses a missing location`() {
        assertNull(redirectTarget(URI("https://index.crates.io/1/x"), null, setOf("https")))
    }
}
