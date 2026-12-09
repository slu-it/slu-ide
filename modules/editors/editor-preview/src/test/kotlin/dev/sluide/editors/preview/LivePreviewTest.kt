package dev.sluide.editors.preview

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.util.WaitForAsyncUtils
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The user-wide live preview switch in `shared.json` ([LivePreview]); the property is a plain one, so no display. */
class LivePreviewTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var store: ProjectDataStore
    private val thread: ExecutorService = NamedThreads.single("sluide-test")
    private val tasks = AtomicInteger()

    /** What the write tasks threw: the executor would swallow it. */
    private val failures = CopyOnWriteArrayList<Throwable>()
    private val counting =
        Executor { task ->
            tasks.incrementAndGet()
            thread.execute {
                try {
                    task.run()
                } catch (e: RuntimeException) {
                    failures += e
                }
            }
        }
    private val mapper = JsonMapper()

    @BeforeEach
    fun setUp() {
        store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
    }

    @AfterEach
    fun tearDown() {
        // An interrupted write task still writes its value: let it finish before the temp folder goes.
        thread.shutdownNow()
        thread.awaitTermination(10, TimeUnit.SECONDS)
    }

    private fun live(delay: Duration = Duration.ZERO) = LivePreview(store, delay, counting)

    /** Waits until the writes queued so far are done: the writer is a single thread. */
    private fun writesDone() {
        thread.submit {}.get(10, TimeUnit.SECONDS)
    }

    private fun seed(json: String) {
        val node = mapper.readTree(json)
        store.updateShared { root -> node.properties().forEach { (name, value) -> root.set(name, value) } }
    }

    private fun stored() = store.readShared()?.get("preview")

    @Test
    fun `on without a saved value`() {
        assertTrue(live().enabled.get())
    }

    @Test
    fun `off is written and read back by a new instance`() {
        val live = live()

        live.enabled.set(false)

        writesDone()
        assertEquals("""{"live":false}""", stored().toString())
        assertFalse(live().enabled.get())
    }

    @Test
    fun `reads once and keeps the value in memory`() {
        seed("""{"preview":{"live":false}}""")
        val live = live()
        assertFalse(live.enabled.get())

        seed("""{"preview":{}}""")

        assertFalse(live.enabled.get())
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"preview":{"live":"no"}}""",
            """{"preview":{"live":0}}""",
            """{"preview":{"live":null}}""",
            """{"preview":{"live":true}}""",
            """{"preview":[false]}""",
            """{"preview":"off"}""",
        ],
    )
    fun `a missing or invalid value reads as on`(json: String) {
        seed(json)

        assertTrue(live().enabled.get())
    }

    @Test
    fun `on removes the key and a preview field left empty, keeping everything else`() {
        seed("""{"colors":{"saved":["#ff0000"]},"preview":{"live":false,"later":"kept"}}""")
        val live = live()

        live.enabled.set(true)
        writesDone()

        assertEquals("""{"saved":["#ff0000"]}""", store.readShared()?.get("colors").toString())
        assertEquals("""{"later":"kept"}""", stored().toString())

        seed("""{"preview":{"live":false}}""")
        live.enabled.set(false)
        live.enabled.set(true)
        writesDone()
        assertNull(stored(), "a preview left empty goes")
        assertEquals("""{"saved":["#ff0000"]}""", store.readShared()?.get("colors").toString())
    }

    @Test
    fun `off keeps the other fields of preview and replaces a preview that is no object`() {
        seed("""{"preview":{"later":"kept"}}""")
        live().enabled.set(false)
        writesDone()
        assertEquals("""{"later":"kept","live":false}""", stored().toString())

        seed("""{"preview":"off"}""")
        live().enabled.set(false)
        writesDone()
        assertEquals("""{"live":false}""", stored().toString())
    }

    @Test
    fun `rapid changes end in one write of the latest value`() {
        // Long enough that the three changes always fall within it, even on a slow runner.
        val live = live(Duration.ofMillis(500))

        live.enabled.set(false)
        live.enabled.set(true)
        live.enabled.set(false)
        writesDone()

        assertEquals(1, tasks.get())
        assertEquals("""{"live":false}""", stored().toString())
    }

    @Test
    fun `quitting writes the pending value at once, and later changes write at once`() {
        // The delayed write is still waiting when the app quits; its daemon thread would die with the JVM.
        val live = live(Duration.ofMinutes(1))
        live.enabled.set(false)

        live.destroy()

        assertEquals("""{"live":false}""", stored().toString())
        live.enabled.set(true)
        assertNull(stored())
        assertEquals(1, tasks.get())
    }

    @Test
    fun `quitting without a change writes nothing`() {
        val live = live()
        live.enabled.get()

        live.destroy()

        assertNull(store.readShared())
    }

    @Test
    fun `a change is written only after the delay`() {
        val live = live(Duration.ofMinutes(1))

        live.enabled.set(false)

        // The writer thread sleeps through the delay, so a marker queued behind it does not run.
        assertFailsWith<TimeoutException> { thread.submit {}.get(500, TimeUnit.MILLISECONDS) }
        assertNull(store.readShared(), "nothing written yet")
    }

    @Test
    fun `on written when the stored preview field is gone leaves no preview field and no warning`() {
        seed("""{"preview":{"live":false}}""")
        val live = live()
        assertFalse(live.enabled.get())
        store.updateShared { it.remove("preview") }

        LogCapture(LivePreview::class.java.name).use { log ->
            live.enabled.set(true)
            writesDone()

            assertEquals(emptyList(), log.messages())
        }
        assertEquals(emptyList(), failures.toList(), "the write did not fail")
        assertNull(stored())
    }

    @Test
    fun `a switch that cannot be saved warns once`() {
        // The shared data file is a folder: it cannot be written.
        val blocked = dir.resolve("blocked")
        Files.createDirectories(blocked.resolve("shared.json"))
        store = ProjectDataStore(blocked.resolve("projects"), blocked.resolve("shared.json"), emptyList())
        val live = live()

        LogCapture(LivePreview::class.java.name).use { log ->
            live.enabled.set(false)
            writesDone()
            live.enabled.set(true)
            writesDone()

            assertEquals(
                listOf(Level.WARNING to "Live preview not saved: the shared data file cannot be written"),
                log.lines.toList(),
            )
        }
    }

    @Test
    fun `a successful write logs nothing`() {
        LogCapture(LivePreview::class.java.name).use { log ->
            live().enabled.set(false)
            writesDone()

            assertEquals(emptyList(), log.messages())
        }
    }

    @Test
    fun `the bean built by Spring writes after its own delay on its own writer thread`() {
        val live = LivePreview(store)

        live.enabled.set(false)

        // The real delay is 300 ms: poll with a deadline for the write.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { stored()?.toString() == """{"live":false}""" }
    }
}
