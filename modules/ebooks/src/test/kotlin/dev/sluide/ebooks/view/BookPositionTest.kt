package dev.sluide.ebooks.view

import dev.sluide.projectdata.ProjectDataStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BookPositionTest {
    @TempDir
    lateinit var dir: Path

    private class MemoryStore(
        var saved: SavedPosition? = null,
    ) : PositionStore {
        constructor(offset: Int) : this(SavedPosition(offset))

        val writes = java.util.concurrent.CopyOnWriteArrayList<SavedPosition>()

        /** The offsets written, in order. */
        val offsets get() = writes.map { it.offset }

        override fun read() = saved

        override fun write(position: SavedPosition) {
            writes += position
            saved = position
        }

        override fun moved(
            from: Path,
            to: Path,
        ) {}
    }

    private val executor = Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }

    private fun awaitIdle() = executor.submit {}.get(10, TimeUnit.SECONDS)

    @Test
    fun `changes within the delay end in one write of the latest`() {
        val store = MemoryStore()
        val position = BookPosition(store, executor, Duration.ofMillis(100))
        position.changed(10)
        position.changed(20)
        position.changed(30)
        awaitIdle()
        assertEquals(listOf(30), store.offsets)
    }

    @Test
    fun `a change after a write is written again`() {
        val store = MemoryStore()
        val position = BookPosition(store, executor, Duration.ofMillis(10))
        position.changed(1)
        awaitIdle()
        position.changed(2)
        awaitIdle()
        assertEquals(listOf(1, 2), store.offsets)
    }

    @Test
    fun `close writes a pending offset at once and ignores later changes`() {
        val store = MemoryStore()
        val position = BookPosition(store, executor, Duration.ofSeconds(30))
        position.changed(42)
        assertTrue(store.writes.isEmpty())
        position.close()
        assertEquals(listOf(42), store.offsets)
        position.changed(50)
        position.close()
        assertEquals(listOf(42), store.offsets)
    }

    @Test
    fun `reads the saved offset within the text`() {
        assertEquals(500, BookPosition(MemoryStore(500), executor).read(1000)?.offset)
        assertEquals(1000, BookPosition(MemoryStore(5000), executor).read(1000)?.offset)
        assertEquals(0, BookPosition(MemoryStore(-3), executor).read(1000)?.offset)
        assertNull(BookPosition(MemoryStore(null), executor).read(1000))
    }

    @Test
    fun `the chapter is written with the latest offset and read back`() {
        val store = MemoryStore()
        val position = BookPosition(store, executor, Duration.ofMillis(100))
        position.changed(10, 1)
        position.changed(20, 2)
        awaitIdle()
        assertEquals(listOf(SavedPosition(20, 2)), store.writes)
        assertEquals(SavedPosition(20, 2), BookPosition(store, executor).read(1000))
    }

    @Test
    fun `project data holds the offset under the ebook field and nothing else`() {
        val data = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val book = dir.resolve("project/book.epub")
        val location = BookLocation(book).apply { projectFolder = dir.resolve("project") }
        val store = ProjectDataPositionStore(data, location)
        assertNull(store.read())
        store.write(SavedPosition(1234))
        assertEquals(SavedPosition(1234), store.read())
        assertEquals("""{"ebook":{"offset":1234}}""", data.fileData(book, dir.resolve("project")).toString())
        store.write(SavedPosition(7, 3))
        assertEquals(SavedPosition(7, 3), ProjectDataPositionStore(data, location).read())
        assertEquals("""{"ebook":{"offset":7,"chapter":3}}""", data.fileData(book, dir.resolve("project")).toString())
        // Data without a chapter (older versions, whole-book mode) reads as no chapter and drops a stale one.
        store.write(SavedPosition(9))
        assertEquals(SavedPosition(9, null), store.read())
    }

    @Test
    fun `a book that was moved saves under its new name`() {
        val data = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val project = dir.resolve("project")
        val location = BookLocation(project.resolve("old.epub")).apply { projectFolder = project }
        val store = ProjectDataPositionStore(data, location)
        location.file = project.resolve("new.epub")
        store.write(SavedPosition(99))
        assertEquals(SavedPosition(99), store.read())
        assertNull(data.fileData(project.resolve("old.epub"), project))
        assertEquals(
            99,
            data
                .fileData(project.resolve("new.epub"), project)
                ?.get("ebook")
                ?.get("offset")
                ?.asInt(),
        )
    }

    private fun offsetIn(
        data: ProjectDataStore,
        book: Path,
        project: Path,
    ) = data
        .fileData(book, project)
        ?.get("ebook")
        ?.get("offset")
        ?.asInt()

    @Test
    fun `an offset written under the old name between the re-key and the move goes to the new name`() {
        val data = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val project = dir.resolve("project")
        val old = project.resolve("old.epub")
        val new = project.resolve("new.epub")
        val location = BookLocation(old).apply { projectFolder = project }
        val position = BookPosition(ProjectDataPositionStore(data, location), executor, Duration.ZERO)
        position.changed(10)
        awaitIdle()
        // As the explorer moves a book: the data is re-keyed first, then the view is told; the writer ran in between.
        data.moved(old, new, project)
        position.changed(20)
        awaitIdle()
        position.moved(old, new) { location.file = new }
        assertEquals(20, offsetIn(data, new, project))
        assertNull(data.fileData(old, project), "nothing is left under the old name")
        position.changed(30)
        awaitIdle()
        assertEquals(30, offsetIn(data, new, project))
        assertNull(data.fileData(old, project))
    }

    @Test
    fun `a move without a write in between keeps the re-keyed position and the old name's other data`() {
        val data = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val project = dir.resolve("project")
        val old = project.resolve("old.epub")
        val new = project.resolve("new.epub")
        val third = project.resolve("third.epub")
        val location = BookLocation(old).apply { projectFolder = project }
        val position = BookPosition(ProjectDataPositionStore(data, location), executor, Duration.ZERO)
        position.changed(10)
        awaitIdle()
        data.moved(old, new, project)
        position.moved(old, new) { location.file = new }
        assertEquals(10, offsetIn(data, new, project))
        assertNull(data.fileData(old, project))
        // Data of another feature under the old name stays where it is.
        data.moved(new, third, project)
        data.updateFileData(new, project) { root -> root.put("other", 1) }
        position.moved(new, third) { location.file = third }
        assertEquals(10, offsetIn(data, third, project))
        assertEquals("""{"other":1}""", data.fileData(new, project).toString())
    }

    @Test
    fun `a move waits for a write under way, so that the write cannot land under the old name after it`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val events = CopyOnWriteArrayList<String>()
        val store =
            object : PositionStore {
                override fun read(): SavedPosition? = null

                override fun write(position: SavedPosition) {
                    events += "write"
                    entered.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    events += "written"
                }

                override fun moved(
                    from: Path,
                    to: Path,
                ) {
                    events += "moved"
                }
            }
        val position = BookPosition(store, executor, Duration.ZERO)
        position.changed(1)
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        val mover =
            Thread { position.moved(dir.resolve("old.epub"), dir.resolve("new.epub")) { events += "relocated" } }
                .apply { start() }
        // The mover blocks on the write's lock, or (without one) has moved already.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (mover.state != Thread.State.BLOCKED && "relocated" !in events && System.nanoTime() < deadline) {
            Thread.sleep(1)
        }
        release.countDown()
        mover.join(10_000)
        assertEquals(listOf("write", "written", "relocated", "moved"), events.toList())
    }
}
