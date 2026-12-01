package dev.sluide.editors.jsonyaml.schema

import dev.sluide.jsonschema.DocumentHints
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The app-wide JSON Schema state: the per-file choices and the downloads the banners start. */
class JsonSchemasTest {
    @TempDir
    lateinit var cache: Path

    private val remote = SchemaTestRefs.notAvailable

    @Test
    fun `a choice is kept per file, changes tell the listeners, a closed handle no longer does`() {
        val choices = InMemorySchemaChoices()
        val told = CopyOnWriteArrayList<Path>()
        val a = Path.of("a.json")
        val handle = choices.addListener { told.add(it) }

        choices.set(a, SchemaChoice(null))

        assertEquals(SchemaChoice(null), choices[a])
        assertNull(choices[Path.of("b.json")])
        assertEquals(listOf(a), told.toList())

        choices.set(a, null)
        assertNull(choices[a])
        assertEquals(listOf(a, a), told.toList())

        handle.close()
        choices.set(a, SchemaChoice(null))
        assertEquals(listOf(a, a), told.toList())
    }

    @Test
    fun `a download runs once at a time, with the cancel never set, and a finished one leaves no state`() {
        val release = CountDownLatch(1)
        val done = CountDownLatch(1)
        val started = CopyOnWriteArrayList<Boolean>()
        val downloads =
            SchemaDownloads { _, cancelled ->
                started.add(cancelled())
                release.await(10, TimeUnit.SECONDS)
                DownloadResult(true, "ok", 1)
            }

        downloads.start(remote) { done.countDown() }
        downloads.start(remote) { done.countDown() }

        assertEquals(DownloadState.Running, downloads.stateOf(remote))
        // a second download would start on its own thread with no signal to wait for: a short wait, then count
        Thread.sleep(200)
        release.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        assertEquals(listOf(false), started.toList(), "one download, not cancelled")
        assertNull(downloads.stateOf(remote))
    }

    @Test
    fun `a failed download keeps its message until the next start, a crash becomes a plain message`() {
        var outcome: () -> DownloadResult = { DownloadResult(false, "Could not reach example.invalid.") }
        val downloads = SchemaDownloads { _, _ -> outcome() }

        downloads.startAndWait(remote)
        assertEquals(DownloadState.Failed("Could not reach example.invalid."), downloads.stateOf(remote))

        outcome = { error("with a secret address https://example.invalid/token") }
        downloads.startAndWait(remote)
        assertEquals(DownloadState.Failed("The download failed."), downloads.stateOf(remote))
    }

    private fun SchemaDownloads.startAndWait(ref: SchemaRef) {
        val done = CountDownLatch(1)
        start(ref) { done.countDown() }
        assertTrue(done.await(10, TimeUnit.SECONDS))
    }

    @Test
    fun `every window's listener hears when a download ends, done or failed, until its handle is closed`() {
        var outcome = DownloadResult(true, "ok", 1)
        val schemas =
            JsonSchemas(
                SchemaStore(cache),
                SchemaCatalog(),
                InMemorySchemaChoices(),
                SchemaTestRefs.copies(),
            ) { _, _ -> outcome }
        val first = CopyOnWriteArrayList<String>()
        val second = CopyOnWriteArrayList<String>()
        val firstHandle = schemas.onDownloaded { first.add("end") }
        schemas.onDownloaded { second.add("end") }

        schemas.downloads.startAndWait(remote)
        outcome = DownloadResult(false, "no")
        schemas.downloads.startAndWait(remote)
        firstHandle.close()
        schemas.downloads.startAndWait(remote)

        assertEquals(listOf("end", "end"), first.toList())
        assertEquals(listOf("end", "end", "end"), second.toList())
    }

    @Test
    fun `the default download is the store's, which refuses a schema without an address`() {
        val schemas = JsonSchemas(SchemaStore(cache), SchemaTestRefs.copies())

        schemas.downloads.startAndWait(remote.copy(url = null))

        assertEquals(
            DownloadState.Failed("This schema has no address to download from."),
            schemas.downloads.stateOf(remote.copy(url = null)),
        )
    }

    @Test
    fun `the app's bean has the catalog of the bundle and keeps the choices with the project data`() {
        val data = ProjectDataStore(cache.resolve("projects"), cache.resolve("shared.json"), emptyList())
        val schemas = JsonSchemas(data)
        assertTrue(schemas.catalog.entries().isNotEmpty())
        val noAddress = SchemaTestRefs.notAvailable.copy(url = null)
        schemas.downloads.startAndWait(noAddress)
        assertEquals(
            DownloadState.Failed("This schema has no address to download from."),
            schemas.downloads.stateOf(noAddress),
            "the bean downloads with the store",
        )
        val project = cache.resolve("proj").also { it.createDirectories() }
        val file = project.resolve("package.json")
        schemas.addProjectFolder { project }

        schemas.choices.set(file, SchemaChoice(SchemaTestRefs.packageJson(schemas)))

        assertEquals(
            SchemaChoice(SchemaTestRefs.packageJson(schemas)),
            JsonSchemas(data)
                .also {
                    it.addProjectFolder { project }
                }.choices[file],
        )
    }

    @Test
    fun `a chosen catalog entry that is in the cache counts as downloaded, not as missing`() {
        val schemas =
            JsonSchemas(
                SchemaStore(cache),
                SchemaCatalog(),
                InMemorySchemaChoices(),
                SchemaTestRefs.copies(),
            ) { _, _ -> error("no") }
        val entry = SchemaTestRefs.notBundled(schemas)
        val file = cache.resolve("x.json")
        // The store reads its index once; a download that commits updates it, a file put there later is not seen.
        SchemaTestRefs.installDownloaded(cache, entry, "{}")
        val chosen =
            JsonSchemas(
                SchemaStore(cache),
                SchemaCatalog(),
                InMemorySchemaChoices(),
                SchemaTestRefs.copies(),
            ) { _, _ -> error("no") }
        chosen.choices.set(file, SchemaChoice(entry))

        val sources = chosen.schemasForHints(file, "{}", listOf(NO_HINTS), null).map { it?.source }

        assertEquals(listOf(SchemaOrigin.DOWNLOADED), sources)

        val bundled = SchemaTestRefs.packageJson(chosen)
        chosen.choices.set(file, SchemaChoice(bundled))
        assertEquals(
            listOf(SchemaOrigin.BUNDLED),
            chosen.schemasForHints(file, "{}", listOf(NO_HINTS), null).map { it?.source },
            "a bundled schema is not turned into a downloaded one",
        )
    }

    @Test
    fun `a choice listener hears each change until its handle is closed, which counts once however often it closes`() {
        val schemas = JsonSchemas(SchemaStore(cache), SchemaTestRefs.copies())
        val file = cache.resolve("a.json")
        val told = CopyOnWriteArrayList<Path>()

        val first = schemas.onChoiceChanged { told.add(it) }
        val second = schemas.onChoiceChanged { }
        assertEquals(2, schemas.choiceListeners)
        schemas.choices.set(file, SchemaChoice(null))
        assertEquals(listOf(file), told.toList())

        first.close()
        first.close()
        assertEquals(1, schemas.choiceListeners, "closing twice counts once")
        schemas.choices.set(file, null)
        assertEquals(listOf(file), told.toList(), "a closed handle hears nothing")
        second.close()
        assertEquals(0, schemas.choiceListeners)
    }

    @Test
    fun `the default update is the store's, which has nothing to update in an empty cache`() {
        val schemas = JsonSchemas(SchemaStore(cache), SchemaTestRefs.copies())

        assertEquals(
            DownloadResult(true, "There are no downloaded schemas to update."),
            schemas.updateAll { false },
        )
    }

    @Test
    fun `an update runs the store's update with the cancel, tells every listener and returns its result`() {
        val seen = CopyOnWriteArrayList<Boolean>()
        var stop = false
        val result = DownloadResult(true, "Updated 2 downloaded schemas.", 3)
        val schemas =
            JsonSchemas(
                SchemaStore(cache),
                SchemaCatalog(),
                InMemorySchemaChoices(),
                SchemaCopies(cache.resolve("copies")),
                update = { cancelled ->
                    seen.add(cancelled())
                    stop = true
                    seen.add(cancelled())
                    result
                },
            ) { _, _ -> error("no download") }
        val told = CopyOnWriteArrayList<String>()
        schemas.onDownloaded { told.add("one") }
        schemas.onDownloaded { told.add("two") }

        assertEquals(result, schemas.updateAll { stop })

        assertEquals(listOf(false, true), seen.toList(), "the cancel flag is the caller's")
        assertEquals(listOf("one", "two"), told.toList())
    }

    @Test
    fun `an update that crashes becomes a plain message and still tells the listeners`() {
        val schemas =
            JsonSchemas(
                SchemaStore(cache),
                SchemaCatalog(),
                InMemorySchemaChoices(),
                SchemaCopies(cache.resolve("copies")),
                update = { error("with a secret address https://example.invalid/token") },
            ) { _, _ -> error("no download") }
        val told = CopyOnWriteArrayList<String>()
        schemas.onDownloaded { told.add("ended") }

        assertEquals(DownloadResult(false, "The update failed."), schemas.updateAll { false })

        assertEquals(listOf("ended"), told.toList())
    }

    private companion object {
        val NO_HINTS = DocumentHints(null, null, null)
    }
}
