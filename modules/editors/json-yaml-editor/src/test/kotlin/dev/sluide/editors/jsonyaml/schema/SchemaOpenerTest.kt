package dev.sluide.editors.jsonyaml.schema

import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Open Schema's logic: which file opens, what is written to the copies and in which order. */
class SchemaOpenerTest {
    @TempDir
    lateinit var dir: Path

    private val store get() = SchemaStore(dir.resolve("cache"))
    private val copies get() = SchemaCopies(dir.resolve("copies"))
    private val events = CopyOnWriteArrayList<String>()
    private val opened = CountDownLatch(1)
    private val catalog = SchemaCatalog()

    private fun opener(copies: SchemaCopies = this.copies) =
        SchemaOpener(
            store,
            copies,
            open = {
                events += "open ${it.fileName}"
                opened.countDown()
            },
            reload = { events += "reload ${it.fileName}" },
            // No toolkit in a unit test: the "FX thread" is the copy thread.
            onFx = { it.run() },
        )

    @Test
    fun `a bundled schema is copied by its name, the tab reads it again and then opens`() {
        val ref = catalog.entries().first { it.name == "package.json" }
        val copies = copies

        opener(copies).open(ref)

        assertTrue(opened.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("reload package.json.json", "open package.json.json"), events.toList())
        assertEquals(store.text(ref), copies.folder.resolve("package.json.json").readText())
    }

    @Test
    fun `a Kubernetes kind is copied under its name`() {
        val ref = catalog.kubernetesKinds().first { it.name.startsWith("Deployment") }

        opener().open(ref)

        assertTrue(opened.await(10, TimeUnit.SECONDS))
        assertEquals("open Deployment__apps_v1_.json", events.last())
    }

    @Test
    fun `a schema file of the document opens itself and nothing is copied`() {
        val file = dir.resolve("my.schema.json").also { it.writeText("{}") }
        val ref = SchemaRef("file:$file", "my.schema.json", null, SchemaOrigin.LOCAL_FILE)
        val copies = copies

        opener(copies).open(ref)

        assertEquals(listOf("open my.schema.json"), events.toList(), "on the calling thread, no reload")
        assertTrue(
            !java.nio.file.Files
                .exists(copies.folder),
            "no copy was made",
        )
    }

    @Test
    fun `a schema that is not here opens nothing`() {
        val ref = catalog.entries().first { it.source == SchemaOrigin.NOT_AVAILABLE }
        val done = CountDownLatch(1)
        val opener =
            SchemaOpener(
                store,
                copies,
                open = { events += "open" },
                reload = { events += "reload" },
                onFx = { it.run() },
                background = { work -> Thread.startVirtualThread { work.run().also { done.countDown() } } },
            )

        opener.open(ref)

        assertTrue(done.await(10, TimeUnit.SECONDS))
        assertEquals(emptyList(), events.toList())
    }

    @Test
    fun `a copy that cannot be written opens nothing and does not throw`() {
        val blocked = dir.resolve("copies").also { it.writeText("a file where the folder should be") }
        val ref = catalog.entries().first { it.name == "package.json" }
        val opener =
            SchemaOpener(
                store,
                SchemaCopies(blocked),
                open = { events += "open" },
                reload = { events += "reload" },
                onFx = { it.run() },
                background = { it.run() },
            )

        val records = CopyOnWriteArrayList<LogRecord>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    records += record
                }

                override fun flush() = Unit

                override fun close() = Unit
            }
        // System.getLogger answers with this java.util.logging logger when no other backend is installed.
        val logger = Logger.getLogger(SchemaOpener::class.java.name)
        logger.addHandler(handler)
        try {
            opener.open(ref)
        } finally {
            logger.removeHandler(handler)
        }

        assertEquals(emptyList(), events.toList())
        assertEquals(listOf(Level.WARNING), records.map { it.level })
        assertEquals("Could not copy the schema package.json", records.single().message)
    }
}
