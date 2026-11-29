package dev.sluide.jsonschema.store

import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.bundle.Bundle
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** What the store tells the user after a download or an update, and how it judges availability. */
class SchemaStoreMessagesTest {
    @TempDir
    lateinit var cache: Path
    private val server = TestHttpsServer()

    @AfterEach
    fun stopServer() = server.close()

    private fun store() = SchemaStore(cache, server::client, DownloadLimits(), Bundle.default)

    private fun ref(path: String) = SchemaRef("x:$path", "Test", server.base + path, SchemaOrigin.NOT_AVAILABLE)

    @Test
    fun `a download says where from and how many files, in the singular for one`() {
        server.json("/one.json", "{}")
        server.json("/two.json", """{"${'$'}ref":"one.json"}""")
        val store = store()

        assertEquals(
            DownloadResult(
                true,
                "Downloaded the schema from localhost (1 file).",
                1,
            ),
            store.download(ref("/one.json"), {
                false
            }),
        )
        server.json("/three.json", """{"${'$'}ref":"four.json"}""")
        server.json("/four.json", """{"x":1}""")
        assertEquals(
            DownloadResult(true, "Downloaded the schema from localhost (2 files).", 2),
            store.download(ref("/three.json"), { false }),
        )
    }

    @Test
    fun `a schema with no address has nothing to download`() {
        val result = store().download(SchemaRef("urn:x", "X", null, SchemaOrigin.BUNDLED), { false })

        assertEquals(DownloadResult(false, "This schema has no address to download from."), result)
    }

    @Test
    fun `availability of a schema by address needs an address that can be cached`() {
        val store = store()
        assertFalse(store.isAvailable(SchemaRef("x", "X", null, SchemaOrigin.NOT_AVAILABLE)))
        assertFalse(store.isAvailable(SchemaRef("x", "X", null, SchemaOrigin.DOWNLOADED)))
        assertFalse(store.isAvailable(SchemaRef("x", "X", "not a url", SchemaOrigin.NOT_AVAILABLE)))
        assertFalse(store.isAvailable(SchemaRef("x", "X", "ftp://localhost/a.json", SchemaOrigin.DOWNLOADED)))
        assertNull(store.text(SchemaRef("x", "X", null, SchemaOrigin.NOT_AVAILABLE)))
    }

    @Test
    fun `a schema cached under one SchemaStore host is available under the other`() {
        val sha = CacheIndex.sha256("{}".toByteArray())
        Files.createDirectories(cache.resolve("files"))
        Files.writeString(cache.resolve("files/$sha.json"), "{}")
        Files.writeString(
            cache.resolve("index.json"),
            """{"version":1,"entries":[{"url":"https://www.schemastore.org/cargo.json","file":"$sha.json",""" +
                """"fetched":"2026-01-01T00:00:00Z","sha256":"$sha","bytes":2,"root":true}]}""",
        )
        val store = store()

        for (host in listOf("www", "json")) {
            val ref = SchemaRef("x", "X", "https://$host.schemastore.org/cargo.json", SchemaOrigin.NOT_AVAILABLE)
            assertTrue(store.isAvailable(ref), host)
            assertEquals("{}", store.text(ref), host)
        }
        assertEquals("{}", store.texts.read("https://json.schemastore.org/cargo.json"))
    }

    @Test
    fun `a downloaded schema is available by any spelling of its address`() {
        server.json("/a.json", "{}")
        val store = store()
        assertTrue(store.download(ref("/a.json"), { false }).ok)

        val url = server.base + "/a.json"
        assertTrue(store.isAvailable(SchemaRef("x", "X", url, SchemaOrigin.NOT_AVAILABLE)))
        assertTrue(
            store.isAvailable(
                SchemaRef("x", "X", url.replace("localhost", "LOCALHOST") + "#frag", SchemaOrigin.NOT_AVAILABLE),
            ),
        )
        assertTrue(store.isAvailable(SchemaRef("x", "X", url.replace("https", "http"), SchemaOrigin.NOT_AVAILABLE)))
    }

    @Test
    fun `a local ref with an id that is no path or no file is not readable`() {
        val store = store()
        assertNull(store.text(SchemaRef("plain-name.json", "x", null, SchemaOrigin.LOCAL_FILE)))
        assertNull(store.text(SchemaRef("file:a\u0000b", "x", null, SchemaOrigin.LOCAL_FILE)))
        assertNull(store.text(SchemaRef("file:${cache.resolve("missing.json")}", "x", null, SchemaOrigin.LOCAL_FILE)))
    }

    // Updates

    @Test
    fun `an update without downloads says so`() {
        assertEquals(DownloadResult(true, "There are no downloaded schemas to update."), store().updateAll { false })
    }

    @Test
    fun `an update of one schema says schema in the singular`() {
        server.json("/a.json", "{}")
        val store = store()
        store.download(ref("/a.json"), { false })

        assertEquals(DownloadResult(true, "Updated 1 downloaded schema.", 1), store.updateAll { false })
    }

    @Test
    fun `an update that works says how many schemas it updated and how many files that was`() {
        server.json("/a.json", """{"${'$'}ref":"b.json"}""")
        server.json("/b.json", "{}")
        server.json("/c.json", """{"c":1}""")
        val store = store()
        store.download(ref("/a.json"), { false })
        store.download(ref("/c.json"), { false })

        assertEquals(DownloadResult(true, "Updated 2 downloaded schemas.", 3), store.updateAll { false })
    }

    @Test
    fun `an update that fails for some says how many worked and from which hosts it failed`() {
        server.json("/a.json", """{"a":1}""")
        server.json("/b.json", """{"b":1}""")
        server.json("/c.json", """{"c":1}""")
        val store = store()
        listOf("/a.json", "/b.json", "/c.json").forEach { store.download(ref(it), { false }) }
        server.json("/b.json", "gone", status = 500)

        val result = store.updateAll { false }

        assertEquals(
            DownloadResult(
                false,
                "Updated 2 of 3 downloaded schemas. The old files are kept for those that could not be fetched from localhost.",
                2,
            ),
            result,
        )
    }

    @Test
    fun `an update names the host of the file that failed, not of the schema that needs it`() {
        server.json("/a.json", """{"${'$'}ref":"https://127.0.0.1:${server.port}/c.json"}""")
        server.json("/c.json", """{"c":1}""")
        val store = store()
        assertTrue(store.download(ref("/a.json"), { false }).ok)
        server.json("/c.json", "gone", status = 500)

        val result = store.updateAll { false }

        assertEquals(
            DownloadResult(
                false,
                "Updated 0 of 1 downloaded schemas. The old files are kept for those that could not be fetched from 127.0.0.1.",
                0,
            ),
            result,
        )
    }

    private fun assertUpdateNamesOnly127(change: () -> Unit) {
        server.json("/a.json", """{"${'$'}ref":"https://127.0.0.1:${server.port}/c.json"}""")
        server.json("/c.json", """{"c":1}""")
        val store = store()
        assertTrue(store.download(ref("/a.json"), { false }).ok)
        change()

        assertEquals(
            DownloadResult(
                false,
                "Updated 0 of 1 downloaded schemas. The old files are kept for those that could not be fetched from 127.0.0.1.",
                0,
            ),
            store.updateAll { false },
        )
    }

    @Test
    fun `an update names the host of a closure file that turned into something that is no JSON`() {
        assertUpdateNamesOnly127 { server.json("/c.json", "<html>sign in</html>") }
    }

    @Test
    fun `an update names the host of a closure file that now redirects in a loop`() {
        assertUpdateNamesOnly127 {
            server.redirect("/c.json", "https://127.0.0.1:${server.port}/d.json")
            server.redirect("/d.json", "https://127.0.0.1:${server.port}/c.json")
        }
    }

    @Test
    fun `an update of a cached entry whose address is no longer allowed names that address's host`() {
        val sha =
            dev.sluide.jsonschema.store.CacheIndex
                .sha256("{}".toByteArray())
        Files.createDirectories(cache.resolve("files"))
        Files.writeString(cache.resolve("files/$sha.json"), "{}")
        Files.writeString(
            cache.resolve("index.json"),
            """{"version":1,"entries":[{"url":"ftp://example.org/a.json","file":"$sha.json",""" +
                """"fetched":"2026-01-01T00:00:00Z","sha256":"$sha","bytes":2,"root":true}]}""",
        )

        assertEquals(
            DownloadResult(
                false,
                "Updated 0 of 1 downloaded schemas. The old files are kept for those that could not be fetched from example.org.",
                0,
            ),
            store().updateAll { false },
        )
    }

    @Test
    fun `an update names each failing host once`() {
        server.json("/a.json", """{"a":1}""")
        server.json("/b.json", """{"b":1}""")
        val store = store()
        store.download(ref("/a.json"), { false })
        store.download(ref("/b.json"), { false })
        server.json("/a.json", "gone", status = 500)
        server.json("/b.json", "gone", status = 500)

        assertEquals(
            "Updated 0 of 2 downloaded schemas. The old files are kept for those that could not be fetched from localhost.",
            store.updateAll { false }.message,
        )
    }

    @Test
    fun `an update cancelled before it starts asks for nothing and says how far it got`() {
        server.json("/a.json", "{}")
        server.json("/b.json", """{"b":1}""")
        val store = store()
        store.download(ref("/a.json"), { false })
        store.download(ref("/b.json"), { false })
        server.requests.clear()

        val result = store.updateAll { true }

        assertEquals(DownloadResult(false, "Update cancelled after 0 of 2 downloaded schemas.", 0), result)
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun `an update cancelled while the second schema is fetched says what was done`() {
        server.json("/a.json", "{}")
        server.json("/b.json", """{"b":1}""")
        val store = store()
        store.download(ref("/a.json"), { false })
        store.download(ref("/b.json"), { false })
        server.requests.clear()

        // The first schema is fetched whole; the stop comes with the request for the second.
        val result = store.updateAll { server.requests.size >= 2 }

        assertEquals(2, server.requests.size)
        assertEquals(DownloadResult(false, "Update cancelled after 1 of 2 downloaded schemas.", 1), result)
    }
}
