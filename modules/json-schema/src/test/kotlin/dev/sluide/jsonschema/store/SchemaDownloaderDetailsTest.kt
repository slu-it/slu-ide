package dev.sluide.jsonschema.store

import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.bundle.Bundle
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.listDirectoryEntries

/** The downloader's decisions in detail: addresses, statuses, redirects, reuse, cancel and its messages. */
class SchemaDownloaderDetailsTest {
    @TempDir
    lateinit var cache: Path
    private val server = TestHttpsServer()

    @AfterEach
    fun stopServer() = server.close()

    private fun store(limits: DownloadLimits = DownloadLimits()) =
        SchemaStore(cache, server::client, limits, Bundle.default)

    private fun ref(url: String) = SchemaRef("x", "X", url, SchemaOrigin.NOT_AVAILABLE)

    private fun at(path: String) = server.base + path

    private fun assertNoRequestAndNothingKept(result: DownloadResult) {
        assertFalse(result.ok, result.message)
        assertEquals(emptyList<String>(), server.requests)
        assertEquals(emptyList<Path>(), cache.listDirectoryEntries())
    }

    // The address that is asked for

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "   ",
            "not a url",
            "ftp://localhost/a.json",
            "file:///etc/passwd",
            "https://",
            "https:///a.json",
            "https://user@localhost/a.json",
            "https://user:pw@localhost/a.json",
            "https://exa mple.com/a.json",
        ],
    )
    fun `an address that is no address a download may use is refused without a request`(url: String) {
        val result = store().download(ref(url), { false })

        assertNoRequestAndNothingKept(result)
        assertEquals("This address is not allowed for a download.", result.message)
    }

    @Test
    fun `an address that is plain http or has an upper-case scheme names its host and asks for nothing`() {
        val plain = store().download(ref("http://localhost:${server.port}/a.json"), { false })
        assertNoRequestAndNothingKept(plain)
        assertEquals("Schemas are only downloaded over https (localhost is not).", plain.message)

        val upper = store().download(ref("HTTPS://localhost:${server.port}/a.json"), { false })
        assertNoRequestAndNothingKept(upper)
        assertEquals("Schemas are only downloaded over https (localhost is not).", upper.message)
    }

    @Test
    fun `an address with spaces around it and a fragment is used trimmed and without the fragment`() {
        server.json("/a.json", "{}")
        val result = store().download(ref("  ${at("/a.json")}#frag  "), { false })

        assertTrue(result.ok, result.message)
        assertEquals(listOf("/a.json"), server.requests)
    }

    // Statuses

    @ParameterizedTest
    @ValueSource(ints = [299, 400, 401, 403, 410, 500, 503])
    fun `a status that is not 200 is a failure that says which`(status: Int) {
        server.json("/a.json", "{}", status = status)
        val result = store().download(ref(at("/a.json")), { false })

        assertFalse(result.ok)
        assertEquals("localhost answered with HTTP $status.", result.message)
        assertEquals(emptyList<Path>(), cache.listDirectoryEntries())
    }

    @Test
    fun `a 404 says the host does not have the schema`() {
        val result = store().download(ref(at("/missing.json")), { false })

        assertEquals("localhost does not have this schema (HTTP 404).", result.message)
    }

    @ParameterizedTest
    @ValueSource(ints = [300, 301, 307, 308, 399])
    fun `every 3xx status with a location is followed`(status: Int) {
        server.on("/old.json") {
            it.responseHeaders.add("Location", at("/new.json"))
            it.sendResponseHeaders(status, -1)
        }
        server.json("/new.json", "{}")
        val result = store().download(ref(at("/old.json")), { false })

        assertTrue(result.ok, result.message)
        assertEquals(listOf("/old.json", "/new.json"), server.requests)
    }

    @Test
    fun `a redirect whose scheme is spelled in capitals is https all the same`() {
        server.redirect("/old.json", "HTTPS://localhost:${server.port}/new.json")
        server.json("/new.json", "{}")
        val result = store().download(ref(at("/old.json")), { false })

        assertTrue(result.ok, result.message)
        assertEquals(listOf("/old.json", "/new.json"), server.requests)
    }

    @Test
    fun `a file has one time budget for all its redirects, not one per hop`() {
        // Four answers of 600 ms: 2.4 s for the file, over the 2 s limit, each one well inside it.
        listOf("a", "b", "c").forEach { name ->
            server.on("/$name.json") {
                Thread.sleep(600) // a slow server: the delay is the input
                it.responseHeaders.add("Location", at("/${(name[0] + 1)}.json"))
                it.sendResponseHeaders(302, -1)
            }
        }
        server.on("/d.json") {
            Thread.sleep(600) // a slow server: the delay is the input
            TestHttpsServer.send(it, 200, "{}")
        }
        val result = store(DownloadLimits(timeoutMillis = 2000)).download(ref(at("/a.json")), { false })

        assertEquals("Downloading from localhost took too long (more than 2 s).", result.message)
    }

    @Test
    fun `a redirect without a usable location is a failure`() {
        server.on("/none.json") { it.sendResponseHeaders(302, -1) }
        server.redirect("/bad.json", "%zz bad")
        val none = store().download(ref(at("/none.json")), { false })
        val bad = store().download(ref(at("/bad.json")), { false })

        assertEquals("localhost sent a redirect that could not be followed.", none.message)
        assertEquals("localhost sent a redirect that could not be followed.", bad.message)
    }

    @Test
    fun `a redirect to an address with credentials or without a host is refused`() {
        server.redirect("/creds.json", "https://user:pw@localhost:${server.port}/x.json")
        server.redirect("/nohost.json", "https:///x.json")
        server.redirect("/plain.json", "http://localhost:${server.port}/x.json")
        val creds = store().download(ref(at("/creds.json")), { false })
        val nohost = store().download(ref(at("/nohost.json")), { false })
        val plain = store().download(ref(at("/plain.json")), { false })

        assertEquals("localhost redirected to an address that is not allowed.", creds.message)
        assertEquals("localhost redirected to an address that is not allowed.", nohost.message)
        assertEquals("localhost redirected to an address that is not https, which is not followed.", plain.message)
        assertFalse(server.requests.any { it.contains("x.json") }, server.requests.toString())
    }

    @Test
    fun `five redirects are followed, a sixth is too many`() {
        (0 until 5).forEach { server.redirect("/r$it.json", at("/r${it + 1}.json")) }
        server.json("/r5.json", "{}")
        val five = store().download(ref(at("/r0.json")), { false })
        assertTrue(five.ok, five.message)
        assertEquals(6, server.requests.size, server.requests.toString())

        server.requests.clear()
        server.redirect("/r5.json", at("/r6.json"))
        server.json("/r6.json", "{}")
        val six = store().download(ref(at("/r0.json")), { false })

        assertFalse(six.ok)
        assertEquals("localhost redirected too many times.", six.message)
        assertEquals(6, server.requests.size, server.requests.toString())
    }

    // The size limit as the server states it

    @Test
    fun `a body announced as too large is refused before any of it is read`() {
        val release = java.util.concurrent.CountDownLatch(1)
        server.on("/a.json") { exchange ->
            exchange.sendResponseHeaders(200, 2000)
            exchange.responseBody.flush()
            // Nothing follows: only the announced length can have refused it.
            release.await(5, java.util.concurrent.TimeUnit.SECONDS)
        }
        val start = System.nanoTime()
        val result =
            store(
                DownloadLimits(timeoutMillis = 4000, maxBytes = 1000),
            ).download(ref(at("/a.json")), { false })
        release.countDown()

        assertEquals("A file from localhost is larger than 1000 bytes.", result.message)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3000)
    }

    @Test
    fun `a body announced at the limit is read`() {
        val body = """{"a":"${"x".repeat(50)}"}"""
        server.json("/a.json", body)
        val result = store(DownloadLimits(maxBytes = body.length.toLong())).download(ref(at("/a.json")), { false })

        assertTrue(result.ok, result.message)
    }

    // The timeout in words

    @Test
    fun `a timeout that is whole seconds is said in seconds, another in milliseconds`() {
        server.on("/a.json") { Thread.sleep(3000) } // the stall is the input: a server that never answers
        val whole = store(DownloadLimits(timeoutMillis = 1000)).download(ref(at("/a.json")), { false })
        val part = store(DownloadLimits(timeoutMillis = 300)).download(ref(at("/a.json")), { false })

        assertEquals("Downloading from localhost took too long (more than 1 s).", whole.message)
        assertEquals("Downloading from localhost took too long (more than 300 ms).", part.message)
    }

    // Cancel and interrupt

    @Test
    fun `a download cancelled while a body arrives stops at the next piece`() {
        val first = AtomicBoolean(false)
        server.on("/a.json") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write("""{"a":""".toByteArray())
            exchange.responseBody.flush()
            first.set(true)
            Thread.sleep(300) // the second piece comes after the client could look at the first
            exchange.responseBody.write("1}".toByteArray())
        }
        val result = store().download(ref(at("/a.json")), { first.get() })

        assertEquals("Download cancelled.", result.message)
        assertEquals(emptyList<Path>(), cache.listDirectoryEntries())
    }

    @Test
    fun `an interrupted download ends as cancelled and keeps the thread's interrupt`() {
        val asked = java.util.concurrent.CountDownLatch(1)
        server.on("/a.json") {
            asked.countDown()
            Thread.sleep(3000) // the stall is the input: the thread is interrupted while it waits
        }
        val result = AtomicReference<DownloadResult>()
        val interrupted = AtomicBoolean(false)
        val worker =
            Thread {
                result.set(store().download(ref(at("/a.json")), { false }))
                interrupted.set(Thread.currentThread().isInterrupted)
            }
        worker.start()
        assertTrue(asked.await(5, java.util.concurrent.TimeUnit.SECONDS))
        worker.interrupt()
        worker.join(5000)

        assertEquals("Download cancelled.", result.get().message)
        assertTrue(interrupted.get())
    }

    @Test
    fun `a connection that breaks in the middle of the body is unreachable, not slow`() {
        server.on("/a.json") { exchange ->
            exchange.sendResponseHeaders(200, 100)
            exchange.responseBody.write("""{"a":""".toByteArray())
            exchange.responseBody.flush()
            // The handler ends with 94 bytes missing: the server drops the connection.
        }
        val result = store(DownloadLimits(timeoutMillis = 4000)).download(ref(at("/a.json")), { false })

        assertEquals("Could not reach localhost.", result.message)
    }

    // Reuse inside and between downloads

    @Test
    fun `refs are fetched by their normalized address and the unusable ones are left alone`() {
        server.json(
            "/a.json",
            """{"allOf":[{"${'$'}ref":"HTTPS://LOCALHOST:${server.port}/c.json"},""" +
                """{"${'$'}ref":"https://user:pw@localhost:${server.port}/d.json"},{"${'$'}ref":"%zz bad"},""" +
                """{"${'$'}ref":"HTTP://json-schema.org/draft-07/schema#"},{"${'$'}ref":"mailto:x@y.test"}]}""",
        )
        server.json("/c.json", "{}")
        server.json("/d.json", "{}")
        val result = store().download(ref(at("/a.json")), { false })

        assertTrue(result.ok, result.message)
        assertEquals(2, result.files)
        assertEquals(listOf("/a.json", "/c.json"), server.requests)
    }

    @Test
    fun `a root id on plain http does not turn the relative refs into plain http`() {
        server.json(
            "/s/a.json",
            """{"${'$'}id":"http://localhost:${server.port}/other/a.json","allOf":[{"${'$'}ref":"b.json"}]}""",
        )
        server.json("/s/b.json", "{}")
        val result = store().download(ref(at("/s/a.json")), { false })

        assertTrue(result.ok, result.message)
        assertEquals(listOf("/s/a.json", "/s/b.json"), server.requests)
    }

    @Test
    fun `a file that two documents name is asked for once`() {
        server.json("/a.json", """{"allOf":[{"${'$'}ref":"b.json"},{"${'$'}ref":"c.json"}]}""")
        server.json("/b.json", """{"${'$'}ref":"c.json"}""")
        server.json("/c.json", "{}")
        val result = store().download(ref(at("/a.json")), { false })

        assertTrue(result.ok, result.message)
        assertEquals(3, result.files)
        assertEquals(listOf("/a.json", "/b.json", "/c.json"), server.requests)
    }

    @Test
    fun `a file that an earlier download cached is not asked for again, an update asks for it`() {
        server.json("/b.json", """{"v":1}""")
        server.json("/a.json", """{"${'$'}ref":"b.json"}""")
        val store = store()
        assertTrue(store.download(ref(at("/b.json")), { false }).ok)
        server.requests.clear()

        val second = store.download(ref(at("/a.json")), { false })

        assertTrue(second.ok, second.message)
        assertEquals(1, second.files)
        assertEquals(listOf("/a.json"), server.requests)
        server.requests.clear()
        val update = store.updateAll { false }
        assertEquals(3, update.files)
        assertEquals(listOf("/a.json", "/b.json", "/b.json"), server.requests.sorted())
    }

    @Test
    fun `a ref to plain http that the cache or the bundle already has is not a refusal`() {
        server.json(
            "/a.json",
            """{"allOf":[{"${'$'}ref":"http://json-schema.org/draft-07/schema#"},""" +
                """{"${'$'}ref":"http://localhost:${server.port}/c.json"}]}""",
        )
        server.json("/c.json", "{}")
        val store = store()
        assertTrue(store.download(ref(at("/c.json")), { false }).ok)
        server.requests.clear()

        val result = store.download(ref(at("/a.json")), { false })

        assertTrue(result.ok, result.message)
        assertEquals(listOf("/a.json"), server.requests)
    }

    // Saving

    @Test
    fun `a cache that cannot take the index fails and keeps neither files nor staging`() {
        server.json("/a.json", "{}")
        // A folder where the index file should go: the atomic replace of the index cannot succeed.
        Files.createDirectories(cache.resolve("index.json"))
        val result = store().download(ref(at("/a.json")), { false })

        assertFalse(result.ok)
        assertEquals("The downloaded schema from localhost could not be saved.", result.message)
        assertEquals(emptyList<Path>(), cache.resolve("files").listDirectoryEntries())
        assertEquals(setOf("index.json", "files"), cache.listDirectoryEntries().map { it.fileName.toString() }.toSet())
    }

    @Test
    fun `a cache folder that cannot be made fails in words`() {
        server.json("/a.json", "{}")
        val blocked = cache.resolve("blocked")
        Files.writeString(blocked, "a file where the folder should be")
        val result =
            SchemaStore(
                blocked,
                server::client,
                DownloadLimits(),
                Bundle.default,
            ).download(ref(at("/a.json")), {
                false
            })

        assertFalse(result.ok)
        assertEquals("The folder for downloaded schemas could not be used.", result.message)
        assertEquals(emptyList<String>(), server.requests)
    }

    // The public constructor

    @Test
    fun `the store made with a folder only uses the system's trust and so refuses a self-signed server`() {
        server.json("/a.json", "{}")
        val result = SchemaStore(cache).download(ref(at("/a.json")), { false })

        assertFalse(result.ok)
        assertEquals("Could not reach localhost.", result.message)
        assertEquals(emptyList<Path>(), cache.listDirectoryEntries())
    }

    @Test
    fun `the host of an address is its host and nothing else`() {
        assertEquals("example.com", SchemaDownloader.hostOf("https://user:pw@example.com:8443/secret/a.json?token=1#f"))
        assertEquals("the server", SchemaDownloader.hostOf("not a url"))
        assertEquals("the server", SchemaDownloader.hostOf("/relative/only.json"))
        assertEquals("the server", SchemaDownloader.hostOf(""))
    }
}
