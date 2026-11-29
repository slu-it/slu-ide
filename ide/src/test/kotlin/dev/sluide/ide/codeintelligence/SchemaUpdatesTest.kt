package dev.sluide.ide.codeintelligence

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The run of Update Downloaded Schemas: its task row and cancel, one run at a time, the message it shows. */
class SchemaUpdatesTest {
    @TempDir
    lateinit var cache: Path

    private val release = CountDownLatch(1)
    private val inUpdate = CountDownLatch(1)
    private val calls = AtomicInteger()
    private val sawCancel = AtomicBoolean()
    private val shown = CopyOnWriteArrayList<String>()
    private var shownDone = CountDownLatch(1)
    private var result = DownloadResult(true, "Updated 1 downloaded schemas.", 1)
    private val tasks = BackgroundTasks.forTests()

    private fun schemas() =
        JsonSchemas(
            SchemaStore(cache),
            SchemaCatalog(),
            InMemorySchemaChoices(),
            SchemaCopies(cache.resolve("copies")),
            update = { cancelled ->
                calls.incrementAndGet()
                inUpdate.countDown()
                release.await(10, TimeUnit.SECONDS)
                sawCancel.set(cancelled())
                result
            },
        ) { _, _ -> error("no download") }

    private fun updates(): SchemaUpdates =
        SchemaUpdates(schemas(), tasks, onFx = { it.run() }).also {
            it.showResult = { _, message ->
                shown += message
                shownDone.countDown()
            }
        }

    @Test
    fun `an update is a task row while it runs, a second start does nothing, the message shows after`() {
        val updates = updates()

        updates.start(null)
        assertTrue(inUpdate.await(10, TimeUnit.SECONDS))

        assertTrue(updates.running.get())
        assertEquals(listOf("Updating downloaded JSON Schemas"), tasks.shown.map { it.name.get() })
        updates.start(null)
        release.countDown()
        assertTrue(shownDone.await(10, TimeUnit.SECONDS))

        assertEquals(1, calls.get(), "one update, not two")
        assertEquals(listOf("Updated 1 downloaded schemas."), shown.toList())
        assertFalse(updates.running.get())
        assertEquals(emptyList(), tasks.shown.toList(), "the row is gone")
    }

    @Test
    fun `the row's cancel sets the flag the update reads`() {
        val updates = updates()
        updates.start(null)
        assertTrue(inUpdate.await(10, TimeUnit.SECONDS))

        tasks.shown.single().cancel()
        release.countDown()
        assertTrue(shownDone.await(10, TimeUnit.SECONDS))

        assertTrue(sawCancel.get())
    }

    @Test
    fun `without a cancel the flag stays unset`() {
        val updates = updates()
        updates.start(null)
        release.countDown()
        assertTrue(shownDone.await(10, TimeUnit.SECONDS))

        assertFalse(sawCancel.get())
    }

    @Test
    fun `an empty message becomes a plain one, and a new update can start after one ended`() {
        result = DownloadResult(true, "")
        val updates = updates()
        release.countDown()

        updates.start(null)
        assertTrue(shownDone.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("No downloaded schemas to update."), shown.toList())

        shownDone = CountDownLatch(1)
        updates.start(null)
        assertTrue(shownDone.await(10, TimeUnit.SECONDS))
        assertEquals(2, calls.get(), "a second update ran after the first ended")
        assertEquals(2, shown.size)
    }

    @Test
    fun `the result is not shown to a window that has closed, the item is free again`() {
        val updates = updates()
        val ended = CountDownLatch(1)
        updates.running.subscribe { _, now -> if (!now) ended.countDown() }
        release.countDown()

        updates.start(null) { false }

        assertTrue(ended.await(10, TimeUnit.SECONDS))
        assertEquals(emptyList(), shown.toList())
        assertFalse(updates.running.get())
    }
}
