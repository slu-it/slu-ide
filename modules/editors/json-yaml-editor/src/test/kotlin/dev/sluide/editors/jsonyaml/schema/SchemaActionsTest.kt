package dev.sluide.editors.jsonyaml.schema

import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The entries the schema status menu gets: their labels and order, for which schemas Open Schema is offered. */
class SchemaActionsTest {
    @TempDir
    lateinit var dir: Path

    private fun schemas(): JsonSchemas =
        JsonSchemas(
            SchemaStore(dir.resolve("cache")),
            SchemaCatalog(),
            InMemorySchemaChoices(),
            SchemaTestRefs.copies(),
        ) { _, _ ->
            DownloadResult(false, "no")
        }

    private fun actions(schemas: JsonSchemas) =
        SchemaActions(schemas, SchemaOpener(schemas.store, SchemaCopies(dir.resolve("copies")), {}, {}))

    private fun labels(
        schemas: JsonSchemas,
        found: List<SchemaRef>,
    ) = actions(schemas).actions(Path.of("a.json"), found, null).map { it.label }

    @Test
    fun `one bundled schema gives Choose Schema and Open Schema`() {
        val schemas = schemas()

        assertEquals(
            listOf("Choose Schema…", "Open Schema"),
            labels(schemas, listOf(SchemaTestRefs.packageJson(schemas))),
        )
    }

    @Test
    fun `several schemas give an Open Schema entry each, named`() {
        val schemas = schemas()
        val kind = schemas.catalog.kubernetesKinds().first()

        assertEquals(
            listOf("Choose Schema…", "Open Schema: package.json", "Open Schema: ${kind.name}"),
            labels(schemas, listOf(SchemaTestRefs.packageJson(schemas), kind)),
        )
    }

    @Test
    fun `a schema that is not downloaded gets no Open Schema, a local file does`() {
        val schemas = schemas()
        val file = dir.resolve("s.json").also { it.writeText("{}") }
        val local = SchemaRef("file:$file", "s.json", null, SchemaOrigin.LOCAL_FILE)

        assertEquals(listOf("Choose Schema…"), labels(schemas, listOf(SchemaTestRefs.notAvailable)))
        assertEquals(listOf("Choose Schema…", "Open Schema"), labels(schemas, listOf(local)))
        assertEquals(listOf("Choose Schema…"), labels(schemas, emptyList()))
    }

    @Test
    fun `a downloaded schema gets Open Schema`() {
        val entry = SchemaTestRefs.notBundled(schemas())
        SchemaTestRefs.installDownloaded(dir.resolve("cache"), entry, "{}")
        val schemas = schemas()

        assertEquals(listOf("Choose Schema…", "Open Schema"), labels(schemas, listOf(entry)))
    }

    @Test
    fun `the chooser rows are built in the background and shown through the FX hand-over`() {
        val schemas = schemas()
        val backgroundJobs = mutableListOf<Runnable>()
        val fxJobs = mutableListOf<Runnable>()
        val actions =
            SchemaActions(
                schemas,
                SchemaOpener(schemas.store, SchemaCopies(dir.resolve("copies")), {}, {}),
                onFx = { fxJobs += it },
                background = { backgroundJobs += it },
            )
        var shown: Pair<List<SchemaChooserItem>, Int?>? = null

        actions.loadChooser(SchemaChoice(SchemaTestRefs.packageJson(schemas))) { items, selected ->
            shown =
                items to selected
        }

        assertEquals(1, backgroundJobs.size, "the rows wait for the background thread")
        assertTrue(fxJobs.isEmpty())
        assertNull(shown)
        backgroundJobs.single().run()
        assertNull(shown, "the chooser is shown by the FX hand-over, not by the background job")
        fxJobs.single().run()
        val (items, selected) = shown!!
        assertEquals("package.json", items[selected!!].ref.name)
    }

    private fun rows(
        schemas: JsonSchemas,
        choice: SchemaChoice?,
    ): Pair<List<SchemaChooserItem>, Int?> {
        val actions =
            SchemaActions(
                schemas,
                SchemaOpener(schemas.store, SchemaCopies(dir.resolve("copies")), {}, {}),
                onFx = { it.run() },
                background = { it.run() },
            )
        var shown: Pair<List<SchemaChooserItem>, Int?>? = null
        actions.loadChooser(choice) { items, selected -> shown = items to selected }
        return shown!!
    }

    @Test
    fun `the chooser asks the store which catalog entries are downloaded and selects the choice's row`() {
        val catalog = SchemaCatalog()
        val downloaded = SchemaTestRefs.notBundled(catalog)
        SchemaTestRefs.installDownloaded(dir.resolve("cache"), downloaded, "{}")
        val schemas = schemas()

        val (items, selected) = rows(schemas, SchemaChoice(downloaded.copy(source = SchemaOrigin.DOWNLOADED)))

        assertEquals("downloaded", items.single { it.ref.id == downloaded.id }.detail)
        assertEquals(downloaded.id, items[selected!!].ref.id)
        assertTrue(items.none { it.detail == "downloaded" && it.ref.id != downloaded.id })
        val first = rows(schemas, null).first.first().ref
        assertEquals(0, rows(schemas, SchemaChoice(first)).second, "the first row can be the selected one")
        assertNull(rows(schemas, null).second, "no choice, no row selected")
        assertNull(rows(schemas, SchemaChoice(null)).second, "no schema chosen, no row selected")
        assertNull(rows(schemas, SchemaChoice(SchemaTestRefs.notAvailable)).second, "a row that is not there")
    }
}
