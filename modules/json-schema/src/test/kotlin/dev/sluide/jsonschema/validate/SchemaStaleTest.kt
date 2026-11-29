package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.bundle.Bundle
import dev.sluide.jsonschema.store.DownloadLimits
import dev.sluide.jsonschema.store.TestHttpsServer
import dev.sluide.jsonschema.validate.SchemaFixtures.check
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeRef
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeStore
import dev.sluide.jsonschema.validate.SchemaFixtures.json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.concurrent.CopyOnWriteArrayList

/** A compiled schema is as old as its text: a download, an update or an edit of a local file replaces it. */
class SchemaStaleTest {
    @TempDir
    lateinit var cache: Path
    private val server = TestHttpsServer()
    private val opened = CopyOnWriteArrayList<String>()

    @AfterEach
    fun stopServer() = server.close()

    private fun messages(
        store: SchemaStore,
        ref: SchemaRef,
        text: String,
    ): List<String> =
        check(store, ref, json(text), text).map { Regex("Expected an? (\\w+)").find(it.message)!!.groupValues[1] }

    @Test
    fun `a download that replaces the text of a schema is what the next validation uses`() {
        server.json("/s.json", """{"type":"string"}""")
        val store = SchemaStore(cache, server::client, DownloadLimits(), Bundle.default)
        val ref = SchemaRef("catalog:T", "T", server.base + "/s.json", SchemaOrigin.NOT_AVAILABLE)
        store.download(ref) { false }
        assertEquals(listOf("string"), messages(store, ref, "1"))

        server.json("/s.json", """{"type":"boolean"}""")
        store.download(ref) { false }

        assertEquals(listOf("boolean"), messages(store, ref, "1"))
    }

    @Test
    fun `an update of the downloaded schemas is what the next validation uses`() {
        server.json("/s.json", """{"type":"string"}""")
        val store = SchemaStore(cache, server::client, DownloadLimits(), Bundle.default)
        val ref = SchemaRef("catalog:T", "T", server.base + "/s.json", SchemaOrigin.NOT_AVAILABLE)
        store.download(ref) { false }
        assertEquals(listOf("string"), messages(store, ref, "1"))

        server.json("/s.json", """{"type":"boolean"}""")
        store.updateAll { false }

        assertEquals(listOf("boolean"), messages(store, ref, "1"))
    }

    @Test
    fun `an edited local schema is read again, by its size or by its time`() {
        val file = cache.resolve("local.json")
        Files.writeString(file, """{"type":"string"}""")
        val ref = SchemaRef("file:$file", "local.json", null, SchemaOrigin.LOCAL_FILE)
        val store = fakeStore(cache, emptyMap())
        assertEquals(listOf("string"), messages(store, ref, "1"))

        // another size
        Files.writeString(file, """{"type":"boolean"}""")
        assertEquals(listOf("boolean"), messages(store, ref, "1"))

        // the same size, another time
        Files.writeString(file, """{"type":"string" }""")
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_000_000L))
        Files.writeString(file, """{"type":"object" }""".replace("object", "number"))
        Files.setLastModifiedTime(file, FileTime.fromMillis(2_000_000L))
        assertEquals(listOf("number"), messages(store, ref, "true"))
    }

    @Test
    fun `an edited local schema of the same time is read again by its size`() {
        val file = cache.resolve("local.json")
        val time = FileTime.fromMillis(5_000_000L)
        Files.writeString(file, """{"type":"string"}""")
        Files.setLastModifiedTime(file, time)
        val ref = SchemaRef("file:$file", "local.json", null, SchemaOrigin.LOCAL_FILE)
        val store = fakeStore(cache, emptyMap())
        assertEquals(listOf("string"), messages(store, ref, "1"))

        Files.writeString(file, """{"type":"boolean" }""")
        Files.setLastModifiedTime(file, time)

        assertEquals(listOf("boolean"), messages(store, ref, "1"))
    }

    @Test
    fun `an unchanged local schema is read once`() {
        val file = cache.resolve("local.json")
        Files.writeString(file, """{"type":"string"}""")
        val ref = SchemaRef("file:$file", "local.json", null, SchemaOrigin.LOCAL_FILE)
        val store = fakeStore(cache, emptyMap(), opened::add)

        repeat(3) { messages(store, ref, "1") }

        // the bundle is not asked for a local file at all; the compiled schema is what the second call finds
        assertEquals(listOf("string"), messages(store, ref, "1"))
        assertEquals(emptyList<String>(), opened.filter { it.startsWith("schemas/") })
    }

    @Test
    fun `a schema the library refuses is not parsed again until its text changes`() {
        val store = fakeStore(cache, mapOf("s0.json" to "{"), opened::add)

        repeat(3) { assertEquals(emptyList<SchemaFinding>(), check(store, fakeRef("s0.json"), json("1"), "1")) }

        assertEquals(1, opened.count { it == "schemas/s0.json" })
    }

    @Test
    fun `a schema with a part that is nowhere is not run again either`() {
        val store =
            fakeStore(cache, mapOf("s0.json" to """{"${'$'}ref":"https://elsewhere.test/x.json"}"""), opened::add)

        repeat(3) { assertEquals(emptyList<SchemaFinding>(), check(store, fakeRef("s0.json"), json("1"), "1")) }

        assertEquals(1, opened.count { it == "schemas/s0.json" })
    }

    @Test
    fun `a schema with a part that is not downloaded yet works once the part is`() {
        server.json("/part.json", """{"type":"string"}""")
        val bundleFiles = mapOf("s0.json" to """{"${'$'}ref":"${server.base}/part.json"}""")
        val store = fakeStore(cache, bundleFiles, client = server::client)
        val ref = fakeRef("s0.json")
        val part = SchemaRef("catalog:Part", "Part", server.base + "/part.json", SchemaOrigin.NOT_AVAILABLE)
        assertEquals(emptyList<String>(), messages(store, ref, "1"))

        store.download(part) { false }

        assertEquals(listOf("string"), messages(store, ref, "1"))
    }

    @Test
    fun `a run that fails after a download does not break the schema the download made`() {
        server.json("/part.json", """{"type":"string"}""")
        val bundleFiles = mapOf("s0.json" to """{"${'$'}ref":"${server.base}/part.json"}""")
        val store = fakeStore(cache, bundleFiles, client = server::client)
        val ref = fakeRef("s0.json")
        val part = SchemaRef("catalog:Part", "Part", server.base + "/part.json", SchemaOrigin.NOT_AVAILABLE)
        val before = store.compiler.compiled(store, ref)!!
        store.download(part) { false }
        assertEquals(listOf("string"), messages(store, ref, "1"))

        // the run that started before the download fails after it
        before.markBroken()

        assertEquals(listOf("string"), messages(store, ref, "1"))
    }

    @Test
    fun `a schema that is too much for one text is not broken for the next`() {
        val items = (1..50).joinToString(",") { """{"type":"object"}""" }
        val store = fakeStore(cache, mapOf("s0.json" to """{"items":{"allOf":[$items]}}"""))
        val big = "[" + (1..200).joinToString(",") { "{}" } + ",1]"
        val tiny = ValidationLimits(maxSteps = 1000)

        val refused =
            dev.sluide.jsonschema.SchemaValidation.validate(
                store,
                fakeRef("s0.json"),
                json(big),
                { false },
                tiny,
            )
        val later = check(store, fakeRef("s0.json"), json("[1]"), "[1]")

        assertEquals(emptyList<SchemaFinding>(), refused)
        assertEquals(1, later.size)
    }
}
