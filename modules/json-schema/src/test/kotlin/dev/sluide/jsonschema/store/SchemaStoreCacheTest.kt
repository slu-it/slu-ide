package dev.sluide.jsonschema.store

import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.bundle.Bundle
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** The bundled-then-cache lookup, availability, persistence, updates and concurrent use of the store. */
class SchemaStoreCacheTest {
    @TempDir
    lateinit var cache: Path
    private val server = TestHttpsServer()

    @AfterEach
    fun stopServer() = server.close()

    private fun store(dir: Path = cache) = SchemaStore(dir, server::client, DownloadLimits(), Bundle.default)

    private fun remote(path: String) =
        SchemaRef("x:$path", "Test $path", server.base + path, SchemaOrigin.NOT_AVAILABLE)

    private val catalog = SchemaCatalog()

    // Availability and text

    @Test
    fun `localFile is the path of a local ref and null for any other`() {
        val store = store()
        val file = cache.resolve("my.schema.json")
        val local = SchemaRef("file:$file", "my.schema.json", null, SchemaOrigin.LOCAL_FILE)
        assertEquals(file, store.localFile(local))
        assertNull(store.localFile(local.copy(source = SchemaOrigin.BUNDLED)))
        assertNull(store.localFile(catalog.entries().first { it.name == "package.json" }))
        assertNull(store.localFile(catalog.kubernetesKinds().first()))
        assertNull(store.localFile(SchemaRef("file:a\u0000b", "x", null, SchemaOrigin.LOCAL_FILE)))
    }

    @Test
    fun `a bundled schema and a Kubernetes kind are available and readable`() {
        val store = store()
        val packageJson = catalog.entries().first { it.name == "package.json" }
        assertTrue(store.isAvailable(packageJson))
        assertTrue("dependencies" in store.text(packageJson)!!)
        val deployment = catalog.kubernetesKinds().first { it.name == "Deployment (apps/v1)" }
        assertTrue(store.isAvailable(deployment))
        assertTrue("Deployment" in store.text(deployment)!!)
    }

    @Test
    fun `a schema that is neither bundled nor downloaded is not available`() {
        val store = store()
        val ref = catalog.entries().first { it.name == "Renovate" }
        assertFalse(store.isAvailable(ref))
        assertNull(store.text(ref))
        assertFalse(store.isAvailable(ref.copy(source = SchemaOrigin.DOWNLOADED)))
        assertNull(store.text(ref.copy(source = SchemaOrigin.DOWNLOADED)))
    }

    @Test
    fun `a bundled ref that the bundle does not hold has no text`() {
        val store = store()
        val ghost = SchemaRef("x", "Ghost", "https://example.com/ghost.json", SchemaOrigin.BUNDLED)
        assertNull(store.text(ghost))
    }

    @Test
    fun `a downloaded schema is available under both of its origins and survives a new store`() {
        server.json("/a.json", """{"title":"A"}""")
        assertTrue(store().download(remote("/a.json"), { false }).ok)

        val reopened = store()
        assertTrue(reopened.isAvailable(remote("/a.json")))
        assertTrue(reopened.isAvailable(remote("/a.json").copy(source = SchemaOrigin.DOWNLOADED)))
        assertEquals("""{"title":"A"}""", reopened.text(remote("/a.json")))
        assertEquals("""{"title":"A"}""", reopened.text(remote("/a.json").copy(source = SchemaOrigin.DOWNLOADED)))
        assertFalse(reopened.isAvailable(remote("/other.json")))
    }

    @Test
    fun `a local file is available while it exists and is a regular file of at most five mebibytes`() {
        val store = store()
        val file = Files.writeString(cache.resolveSibling("local-${System.nanoTime()}.json"), """{"type":"string"}""")
        val ref = SchemaRef("file:$file", file.fileName.toString(), null, SchemaOrigin.LOCAL_FILE)
        try {
            assertTrue(store.isAvailable(ref))
            assertEquals("""{"type":"string"}""", store.text(ref))
            Files.write(file, ByteArray(5 * 1024 * 1024 + 1) { ' '.code.toByte() })
            assertFalse(store.isAvailable(ref))
            assertNull(store.text(ref))
            Files.write(file, ByteArray(5 * 1024 * 1024) { ' '.code.toByte() })
            assertTrue(store.isAvailable(ref))
            assertEquals(5 * 1024 * 1024, store.text(ref)!!.length)
            Files.delete(file)
            assertFalse(store.isAvailable(ref))
            assertNull(store.text(ref))
            assertFalse(store.isAvailable(SchemaRef("file:$cache", "dir", null, SchemaOrigin.LOCAL_FILE)))
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun `a local ref with a path that is not one is not available`() {
        val store = store()
        assertFalse(store.isAvailable(SchemaRef("file:\u0000", "x", null, SchemaOrigin.LOCAL_FILE)))
        assertFalse(store.isAvailable(SchemaRef("not-a-file-id", "x", null, SchemaOrigin.LOCAL_FILE)))
    }

    // SchemaTexts

    @Test
    fun `a text is found by any spelling of a bundled address, before the cache`() {
        val texts = store().texts
        val viaHttp = texts.read("http://json-schema.org/draft-07/schema#")
        assertNotNull(viaHttp)
        assertEquals(viaHttp, texts.read("https://JSON-schema.org/draft-07/schema"))
        assertEquals(
            texts.read("https://json.schemastore.org/package.json"),
            texts.read("https://www.schemastore.org/package.json"),
        )
        assertTrue("urn:sluide:k8s:apps/v1:Deployment".let { texts.read(it) }!!.contains("Deployment"))
        assertNull(texts.read("urn:sluide:k8s:apps/v1:Nope"))
        assertNull(texts.read("https://example.com/unknown.json"))
        assertNull(texts.read("not a uri"))
    }

    @Test
    fun `a cached file that was changed on disk is not read`() {
        server.json("/a.json", """{"title":"A"}""")
        val store = store()
        assertTrue(store.download(remote("/a.json"), { false }).ok)
        val file = cache.resolve("files").listDirectoryEntries().single()
        file.writeText("""{"title":"changed"}""")

        assertNull(store.texts.read(server.base + "/a.json"))
    }

    @Test
    fun `a cached file that was deleted is not read`() {
        server.json("/a.json", """{"title":"A"}""")
        val store = store()
        assertTrue(store.download(remote("/a.json"), { false }).ok)
        Files.delete(cache.resolve("files").listDirectoryEntries().single())

        assertNull(store.texts.read(server.base + "/a.json"))
    }

    @Test
    fun `a damaged index file means an empty cache, and the next download repairs it`() {
        Files.writeString(cache.resolve("index.json"), "{not json")
        server.json("/a.json", "{}")
        val store = store()

        assertFalse(store.isAvailable(remote("/a.json")))
        assertTrue(store.download(remote("/a.json"), { false }).ok)
        assertTrue(store().isAvailable(remote("/a.json")))
    }

    // Updates

    @Test
    fun `updating with nothing downloaded is a success that says so`() {
        val result = store().updateAll { false }

        assertTrue(result.ok, result.message)
        assertEquals(0, result.files)
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun `an update refetches every downloaded schema with its closure`() {
        server.json("/a.json", """{"${'$'}ref":"b.json","v":1}""")
        server.json("/b.json", """{"v":1}""")
        server.json("/c.json", """{"c":1}""")
        val store = store()
        assertTrue(store.download(remote("/a.json"), { false }).ok)
        store.download(remote("/c.json"), { false })
        server.json("/a.json", """{"${'$'}ref":"b.json","v":2}""")
        server.json("/b.json", """{"v":2}""")
        server.json("/c.json", """{"c":2}""")
        server.requests.clear()

        val result = store.updateAll { false }

        assertTrue(result.ok, result.message)
        assertEquals(3, result.files)
        assertEquals(listOf("/a.json", "/b.json", "/c.json"), server.requests.sorted())
        assertEquals("""{"v":2}""", store.texts.read(server.base + "/b.json"))
        assertEquals("""{"${'$'}ref":"b.json","v":2}""", store.texts.read(server.base + "/a.json"))
        assertEquals("""{"c":2}""", store.texts.read(server.base + "/c.json"))
        // The old versions are gone from the folder, not kept next to the new ones.
        assertEquals(3, cache.resolve("files").listDirectoryEntries().size)
    }

    @Test
    fun `an update keeps the old file of a schema that cannot be fetched and updates the others`() {
        server.json("/a.json", """{"v":1}""")
        server.json("/b.json", """{"v":1}""")
        val store = store()
        assertTrue(store.download(remote("/a.json"), { false }).ok)
        store.download(remote("/b.json"), { false })
        server.json("/a.json", """{"v":2}""")
        server.json("/b.json", "gone", status = 500)

        val result = store.updateAll { false }

        assertFalse(result.ok)
        assertEquals(1, result.files)
        assertTrue("localhost" in result.message, result.message)
        assertFalse(
            "b.json" in result.message || "${server.port}" in result.message || "https://" in result.message,
            result.message,
        )
        assertEquals("""{"v":2}""", store.texts.read(server.base + "/a.json"))
        assertEquals("""{"v":1}""", store.texts.read(server.base + "/b.json"))
        assertEquals("""{"v":1}""", store().texts.read(server.base + "/b.json"))
    }

    @Test
    fun `an update where every fetch fails changes nothing on disk`() {
        server.json("/a.json", """{"v":1}""")
        val store = store()
        assertTrue(store.download(remote("/a.json"), { false }).ok)
        val indexBefore = cache.resolve("index.json").readText()
        val filesBefore = cache.resolve("files").listDirectoryEntries().map { it.fileName.toString() }
        server.json("/a.json", "gone", status = 404)

        val result = store.updateAll { false }

        assertFalse(result.ok)
        assertEquals(0, result.files)
        assertEquals(indexBefore, cache.resolve("index.json").readText())
        assertEquals(filesBefore, cache.resolve("files").listDirectoryEntries().map { it.fileName.toString() })
    }

    @Test
    fun `an update that is cancelled stops before the next schema`() {
        server.json("/a.json", "{}")
        server.json("/b.json", "{}")
        val store = store()
        assertTrue(store.download(remote("/a.json"), { false }).ok)
        store.download(remote("/b.json"), { false })
        server.requests.clear()

        val result = store.updateAll { server.requests.isNotEmpty() }

        assertFalse(result.ok)
        assertTrue("cancel" in result.message.lowercase(), result.message)
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `a file that a later download keeps using stays when an update drops it from another closure`() {
        server.json("/a.json", """{"${'$'}ref":"shared.json"}""")
        server.json("/c.json", """{"${'$'}ref":"shared.json"}""")
        server.json("/shared.json", """{"v":1}""")
        val store = store()
        assertTrue(store.download(remote("/a.json"), { false }).ok)
        store.download(remote("/c.json"), { false })
        server.json("/a.json", "{}")

        assertTrue(store.updateAll { false }.ok)
        assertEquals("""{"v":1}""", store.texts.read(server.base + "/shared.json"))
    }

    // Concurrency

    @Test
    fun `readers see a file whole or not at all while downloads replace the index`() {
        val urls = (1..6).map { "/s/$it.json" }
        urls.forEachIndexed { i, path ->
            val closure = """{"${'$'}ref":"x$i.json","pad":"${"p".repeat(20_000)}"}"""
            server.json(path, closure)
            server.json("/s/x$i.json", """{"x":$i}""")
        }
        val store = store()
        val wrong = AtomicReference<String?>(null)
        val done = AtomicBoolean(false)
        val started = CountDownLatch(4)
        val readers = Executors.newFixedThreadPool(4)
        repeat(4) {
            readers.execute {
                started.countDown()
                while (!done.get()) {
                    urls.forEachIndexed { i, path ->
                        val text = store.texts.read(server.base + path)
                        if (text != null &&
                            !(text.startsWith("{\"${'$'}ref\":\"x$i.json\"") && text.endsWith("\"}"))
                        ) {
                            wrong.set(text.take(80))
                        }
                        store.isAvailable(remote(path))
                        val index = cache.resolve("index.json")
                        if (Files.exists(index)) {
                            runCatching { Files.readString(index) }.getOrNull()?.let { raw ->
                                // The index file is replaced in one step: whenever it can be read it is whole JSON.
                                if (!raw.endsWith("}")) wrong.set("index: " + raw.takeLast(80))
                            }
                        }
                    }
                }
            }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        val writers = Executors.newFixedThreadPool(3)
        val results = urls.map { path -> writers.submit<Boolean> { store.download(remote(path), { false }).ok } }
        val allOk = results.all { it.get(30, TimeUnit.SECONDS) }
        done.set(true)
        readers.shutdown()
        writers.shutdown()
        assertTrue(readers.awaitTermination(10, TimeUnit.SECONDS))

        assertNull(wrong.get(), wrong.get())
        assertTrue(allOk)
        urls.forEach { assertTrue(store.isAvailable(remote(it)), it) }
        assertEquals(
            12,
            tools.jackson.databind.json
                .JsonMapper()
                .readTree(
                    cache.resolve("index.json").readText(),
                ).get("entries")
                .size(),
        )
    }

    @Test
    fun `two stores on the same folder add to each other's cache without losing entries`() {
        server.json("/a.json", "{}")
        server.json("/b.json", "{}")
        val first = store()
        val second = store()
        assertTrue(first.download(remote("/a.json"), { false }).ok)
        assertTrue(second.download(remote("/b.json"), { false }).ok)

        val third = store()
        assertTrue(third.isAvailable(remote("/a.json")))
        assertTrue(third.isAvailable(remote("/b.json")))
    }
}
