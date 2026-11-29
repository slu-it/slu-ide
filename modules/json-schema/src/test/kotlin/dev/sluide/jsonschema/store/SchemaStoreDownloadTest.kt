package dev.sluide.jsonschema.store

import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.bundle.Bundle
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText

/** The explicit download against a local HTTPS server: the limits, the refusals and what a failure leaves. */
class SchemaStoreDownloadTest {
    @TempDir
    lateinit var cache: Path
    private val server = TestHttpsServer()

    @AfterEach
    fun stopServer() = server.close()

    private fun store(limits: DownloadLimits = DownloadLimits()) =
        SchemaStore(cache, server::client, limits, Bundle.default)

    private fun ref(
        path: String,
        name: String = "Test schema",
    ) = SchemaRef("catalog:$name", name, server.base + path, SchemaOrigin.NOT_AVAILABLE)

    private fun everythingBelowCache(): List<String> =
        Files.walk(cache).use { stream ->
            stream
                .filter { it != cache }
                .map { cache.relativize(it).toString() }
                .sorted()
                .toList()
        }

    private fun assertHostOnly(
        result: DownloadResult,
        vararg secrets: String,
    ) {
        assertFalse(result.ok, result.message)
        assertTrue("localhost" in result.message, result.message)
        assertFalse("${server.port}" in result.message, "the port is not the host: ${result.message}")
        assertFalse("https://" in result.message || "http://" in result.message, result.message)
        secrets.forEach { assertFalse(it in result.message, "${result.message} names $it") }
    }

    // Success and the closure

    @Test
    fun `a schema is downloaded with its whole ref closure, relative and absolute`() {
        server.json(
            "/s/a.json",
            """{"properties":{"b":{"${'$'}ref":"b.json"},""" +
                """"c":{"${'$'}ref":"${server.base}/other/c.json#/definitions/x"},""" +
                """"l":{"${'$'}ref":"#/definitions/l"}}}""",
        )
        server.json("/s/b.json", """{"items":{"${'$'}ref":"sub/d.json"}}""")
        server.json("/other/c.json", """{"definitions":{"x":{"type":"string"}}}""")
        server.json("/s/sub/d.json", """{"type":"integer"}""")
        val store = store()

        val result = store.download(ref("/s/a.json"), { false })

        assertTrue(result.ok, result.message)
        assertEquals(4, result.files)
        assertTrue("localhost" in result.message, result.message)
        val expected = listOf("/s/a.json", "/s/b.json", "/other/c.json", "/s/sub/d.json")
        assertEquals(expected.sorted(), server.requests.sorted())
        assertEquals("""{"type":"integer"}""", store.texts.read("${server.base}/s/sub/d.json"))
        assertEquals("""{"definitions":{"x":{"type":"string"}}}""", store.texts.read("${server.base}/other/c.json"))
        assertTrue(store.isAvailable(ref("/s/a.json")))
    }

    @Test
    fun `only the schema that was asked for is a root in the index file`() {
        server.json("/a.json", """{"${'$'}ref":"b.json"}""")
        server.json("/b.json", "{}")
        store().download(ref("/a.json"), { false })

        val index = cache.resolve("index.json").readText()
        val entries =
            tools.jackson.databind.json
                .JsonMapper()
                .readTree(index)
                .get("entries")
        assertEquals(2, entries.size())
        val byUrl = entries.values().associateBy { it.get("url").stringValue() }
        assertTrue(byUrl.getValue("${server.base}/a.json").get("root").booleanValue())
        assertFalse(byUrl.getValue("${server.base}/b.json").get("root").booleanValue())
        val a = byUrl.getValue("${server.base}/a.json")
        assertEquals("${a.get("sha256").stringValue()}.json", a.get("file").stringValue())
        assertTrue(cache.resolve("files").resolve(a.get("file").stringValue()).exists())
        assertTrue(a.get("fetched").stringValue().startsWith("20"), a.get("fetched").stringValue())
        val stored = cache.resolve("files").resolve(a.get("file").stringValue())
        assertEquals(a.get("bytes").asLong(), stored.toFile().length())
    }

    @Test
    fun `a ref cycle is fetched once per file`() {
        server.json("/a.json", """{"${'$'}ref":"b.json"}""")
        server.json("/b.json", """{"${'$'}ref":"a.json"}""")
        val result = store().download(ref("/a.json"), { false })

        assertTrue(result.ok, result.message)
        assertEquals(listOf("/a.json", "/b.json"), server.requests.sorted())
    }

    @Test
    fun `refs to bundled schemas, other schemes and the document itself are not fetched`() {
        server.json(
            "/a.json",
            """{"${'$'}id":"${server.base}/a.json",""" +
                """"allOf":[{"${'$'}ref":"http://json-schema.org/draft-07/schema#"},""" +
                """{"${'$'}ref":"https://json.schemastore.org/package.json"},{"${'$'}ref":"urn:example:thing"},""" +
                """{"${'$'}ref":"${server.base}/a.json#/definitions/x"},{"${'$'}ref":"file:///etc/passwd"}]}""",
        )
        val result = store().download(ref("/a.json"), { false })

        assertTrue(result.ok, result.message)
        assertEquals(1, result.files)
        assertEquals(listOf("/a.json"), server.requests)
    }

    @Test
    fun `a ref inside an example or a default is not a ref`() {
        server.json("/a.json", """{"default":{"${'$'}ref":"/nope.json"},"examples":[{"${'$'}ref":"/nope2.json"}]}""")
        val result = store().download(ref("/a.json"), { false })

        assertTrue(result.ok, result.message)
        assertEquals(listOf("/a.json"), server.requests)
    }

    @Test
    fun `a catalog address with a fragment is fetched without it`() {
        server.json("/a.json", "{}")
        val result = store().download(ref("/a.json#/definitions/x"), { false })

        assertTrue(result.ok, result.message)
        assertEquals(listOf("/a.json"), server.requests)
    }

    @Test
    fun `a redirect to another https address is followed`() {
        server.redirect("/old.json", "${server.base}/new.json")
        server.json("/new.json", """{"type":"string"}""")
        val store = store()
        val result = store.download(ref("/old.json"), { false })

        assertTrue(result.ok, result.message)
        assertEquals("""{"type":"string"}""", store.texts.read("${server.base}/old.json"))
        assertEquals(listOf("/old.json", "/new.json"), server.requests)
    }

    @Test
    fun `a relative redirect is followed`() {
        server.redirect("/old.json", "/new.json")
        server.json("/new.json", "{}")
        assertTrue(store().download(ref("/old.json"), { false }).ok)
    }

    // Refusals and failures, each with an unchanged cache

    @Test
    fun `an address that is not https is refused without a request`() {
        val plain = server.base.replace("https", "http") + "/a.json"
        val result = store().download(SchemaRef("x", "X", plain, SchemaOrigin.NOT_AVAILABLE), { false })

        assertFalse(result.ok)
        assertTrue("localhost" in result.message, result.message)
        assertEquals(emptyList<String>(), server.requests)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a schema without an address cannot be downloaded`() {
        val result = store().download(SchemaRef("urn:x", "X", null, SchemaOrigin.BUNDLED), { false })

        assertFalse(result.ok)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `an address with credentials is refused without a request`() {
        val url = server.base.replace("https://", "https://user:secret@") + "/a.json"
        val result = store().download(SchemaRef("x", "X", url, SchemaOrigin.NOT_AVAILABLE), { false })

        assertFalse(result.ok)
        assertFalse("secret" in result.message || "user" in result.message, result.message)
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun `a redirect to plain http is refused and the plain address is never asked`() {
        server.redirect("/a.json", "http://localhost:${server.port}/plain.json")
        val result = store().download(ref("/a.json"), { false })

        assertHostOnly(result, "plain.json")
        assertEquals(listOf("/a.json"), server.requests)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a schema that refers to a plain http address is refused and nothing of it is kept`() {
        server.json("/a.json", """{"${'$'}ref":"http://localhost:${server.port}/plain.json"}""")
        val result = store().download(ref("/a.json"), { false })

        assertHostOnly(result, "plain.json")
        assertEquals(listOf("/a.json"), server.requests)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a redirect loop ends in a failure`() {
        server.redirect("/a.json", "${server.base}/b.json")
        server.redirect("/b.json", "${server.base}/a.json")
        val result = store().download(ref("/a.json"), { false })

        assertHostOnly(result)
        assertTrue(server.requests.size <= 7, server.requests.toString())
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a missing schema fails with the status, naming the host only`() {
        val result = store().download(ref("/secret-path/schema.json?token=abc123"), { false })

        assertHostOnly(result, "secret-path", "abc123", "token", "schema.json")
        assertTrue("404" in result.message, result.message)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a server error fails the same way`() {
        server.json("/a.json", "oops", status = 500)
        val result = store().download(ref("/a.json"), { false })

        assertHostOnly(result)
        assertTrue("500" in result.message, result.message)
    }

    @Test
    fun `a file over the size limit fails and leaves nothing`() {
        server.json("/a.json", """{"x":"${"a".repeat(2000)}"}""")
        val result = store(DownloadLimits(maxBytes = 1000)).download(ref("/a.json"), { false })

        assertHostOnly(result, "a.json")
        assertTrue("larger" in result.message, result.message)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a file exactly at the size limit is accepted`() {
        val body = """{"x":"${"a".repeat(100)}"}"""
        server.json("/a.json", body)
        val result = store(DownloadLimits(maxBytes = body.length.toLong())).download(ref("/a.json"), { false })

        assertTrue(result.ok, result.message)
    }

    @Test
    fun `a body longer than it said is counted by what arrives`() {
        server.on("/a.json") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { out -> repeat(50) { out.write(ByteArray(100) { ' '.code.toByte() }) } }
        }
        val result = store(DownloadLimits(maxBytes = 1000)).download(ref("/a.json"), { false })

        assertHostOnly(result)
        assertTrue("larger" in result.message, result.message)
    }

    @Test
    fun `the default limits are ten seconds, five mebibytes and fifty files`() {
        assertEquals(DownloadLimits(10_000, 5L * 1024 * 1024, 50), DownloadLimits())
    }

    @Test
    fun `a file of the default size limit plus one byte is refused`() {
        server.on("/big.json") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { out ->
                val chunk = ByteArray(64 * 1024) { ' '.code.toByte() }
                var left = 5 * 1024 * 1024 + 1
                while (left > 0) {
                    out.write(chunk, 0, minOf(chunk.size, left))
                    left -= chunk.size
                }
            }
        }
        val result = store().download(ref("/big.json"), { false })

        assertHostOnly(result)
        assertTrue("5 MiB" in result.message, result.message)
    }

    @Test
    fun `a server that answers too slowly fails after the timeout`() {
        server.on("/a.json") { Thread.sleep(3000) } // the stall is the input: a server that never answers
        val start = System.nanoTime()
        val result = store(DownloadLimits(timeoutMillis = 300)).download(ref("/a.json"), { false })

        assertHostOnly(result)
        assertTrue("too long" in result.message, result.message)
        val waited = (System.nanoTime() - start) / 1_000_000
        assertTrue(waited < 2500, "the wait took $waited ms")
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a server that stops in the middle of the body fails after the timeout`() {
        server.on("/a.json") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write("""{"a":""".toByteArray())
            exchange.responseBody.flush()
            Thread.sleep(3000) // the stall is the input: a body that stops
        }
        val start = System.nanoTime()
        val result = store(DownloadLimits(timeoutMillis = 300)).download(ref("/a.json"), { false })

        assertHostOnly(result)
        assertTrue("too long" in result.message, result.message)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2500)
    }

    @Test
    fun `the timeout counts per file, not for the whole download`() {
        // Twelve files of 250 ms: 3 s in all, over the 2.5 s limit, while each file is ten times inside it.
        val names = (1..12).map { "f$it" }
        server.json("/a.json", """{"allOf":[${names.joinToString(",") { """{"${'$'}ref":"$it.json"}""" }}]}""")
        names.forEach { name ->
            server.on("/$name.json") {
                Thread.sleep(250) // a slow server: the delay is the input
                TestHttpsServer.send(it, 200, "{}")
            }
        }
        val result = store(DownloadLimits(timeoutMillis = 2500)).download(ref("/a.json"), { false })

        assertTrue(result.ok, result.message)
    }

    @Test
    fun `a text that is not JSON fails`() {
        server.json("/a.json", "<html>sign in</html>")
        val result = store().download(ref("/a.json"), { false })

        assertHostOnly(result, "html", "sign in")
        assertTrue("JSON" in result.message, result.message)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a document nested deeper than the parser allows fails instead of overflowing`() {
        server.json("/a.json", "[".repeat(100_000) + "]".repeat(100_000))
        val result = store().download(ref("/a.json"), { false })

        assertHostOnly(result)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `an unreachable host is named and nothing else`() {
        val closed = TestHttpsServer()
        val url = closed.base + "/secret/a.json"
        closed.close()
        val result = store().download(SchemaRef("x", "X", url, SchemaOrigin.NOT_AVAILABLE), { false })

        assertFalse(result.ok)
        assertTrue("localhost" in result.message, result.message)
        assertFalse("secret" in result.message, result.message)
    }

    // The file limit

    private fun serveFlatClosure(count: Int) {
        val refs = (1..count).joinToString(",") { """{"${'$'}ref":"f/$it.json"}""" }
        server.json("/a.json", """{"allOf":[$refs]}""")
        (1..count).forEach { server.json("/f/$it.json", "{}") }
    }

    @Test
    fun `a schema with fifty files in all is downloaded`() {
        serveFlatClosure(49)
        val result = store().download(ref("/a.json"), { false })

        assertTrue(result.ok, result.message)
        assertEquals(50, result.files)
    }

    @Test
    fun `a schema that needs more than fifty files fails and keeps nothing`() {
        serveFlatClosure(60)
        val result = store().download(ref("/a.json"), { false })

        assertHostOnly(result)
        assertTrue("50 files" in result.message, result.message)
        assertEquals(50, server.requests.size, "asked ${server.requests.size} times")
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    // Partial failure and cancel

    @Test
    fun `a failure in the closure leaves the cache as it was`() {
        server.json("/first.json", """{"type":"object"}""")
        val store = store()
        assertTrue(store.download(ref("/first.json", "First"), { false }).ok)
        val before = everythingBelowCache()
        val indexBefore = cache.resolve("index.json").readText()

        server.json("/a.json", """{"allOf":[{"${'$'}ref":"ok.json"},{"${'$'}ref":"missing.json"}]}""")
        server.json("/ok.json", "{}")
        val result = store.download(ref("/a.json"), { false })

        assertHostOnly(result, "missing.json")
        assertEquals(before, everythingBelowCache())
        assertEquals(indexBefore, cache.resolve("index.json").readText())
        assertEquals(null, store.texts.read("${server.base}/ok.json"))
        assertFalse(store.isAvailable(ref("/a.json")))
    }

    @Test
    fun `a download that is cancelled before it starts asks for nothing`() {
        server.json("/a.json", "{}")
        val result = store().download(ref("/a.json"), { true })

        assertFalse(result.ok)
        assertTrue("cancel" in result.message.lowercase(), result.message)
        assertEquals(emptyList<String>(), server.requests)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `a download cancelled between files stops and keeps nothing`() {
        server.json("/a.json", """{"allOf":[{"${'$'}ref":"b.json"},{"${'$'}ref":"c.json"}]}""")
        server.json("/b.json", "{}")
        server.json("/c.json", "{}")
        val result = store().download(ref("/a.json"), { server.requests.size >= 2 })

        assertFalse(result.ok)
        assertTrue("cancel" in result.message.lowercase(), result.message)
        assertEquals(2, server.requests.size)
        assertEquals(emptyList<String>(), everythingBelowCache())
    }

    @Test
    fun `nothing is left in the cache folder but the index and the files`() {
        server.json("/a.json", "{}")
        store().download(ref("/a.json"), { false })

        assertEquals(setOf("files", "index.json"), cache.listDirectoryEntries().map { it.fileName.toString() }.toSet())
        assertNotNull(cache.resolve("files").listDirectoryEntries().singleOrNull())
    }
}
