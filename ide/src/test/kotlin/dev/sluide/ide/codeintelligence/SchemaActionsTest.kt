package dev.sluide.ide.codeintelligence

import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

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
        SchemaActions(schemas, SchemaOpener(schemas.store, SchemaCopies(dir.resolve("copies")), {}, {}), {})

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
}
