package dev.sluide.ide.codeintelligence

import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
        val schemas = JsonSchemas(SchemaStore(cache), SchemaCatalog(), InMemorySchemaChoices()) { _, _ -> outcome }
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
        val schemas = JsonSchemas(SchemaStore(cache))

        schemas.downloads.startAndWait(remote.copy(url = null))

        assertEquals(
            DownloadState.Failed("This schema has no address to download from."),
            schemas.downloads.stateOf(remote.copy(url = null)),
        )
    }

    @Test
    fun `the app's bean has the catalog of the bundle`() {
        assertTrue(JsonSchemas().catalog.entries().isNotEmpty())
    }
}
