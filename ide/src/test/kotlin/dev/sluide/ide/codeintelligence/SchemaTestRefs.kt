package dev.sluide.ide.codeintelligence

import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** Refs and schema files the schema source tests choose for a file, to decide the schema by the choice alone. */
internal object SchemaTestRefs {
    /** Known by address, not here: no source may use it. */
    val notAvailable = SchemaRef("remote:x", "Remote X", "https://example.invalid/s.json", SchemaOrigin.NOT_AVAILABLE)

    /** A copies folder that does not exist (nothing writes to it) and is not the user's. */
    fun copies(): SchemaCopies =
        SchemaCopies(Path.of(System.getProperty("java.io.tmpdir"), "sluide-test-copies-${java.util.UUID.randomUUID()}"))

    fun packageJson(schemas: JsonSchemas): SchemaRef = schemas.catalog.entries().first { it.name == "package.json" }

    /** Chooses the schema of the catalog entry package.json for [file]. */
    fun choosePackageJson(
        schemas: JsonSchemas,
        file: Path,
    ) = schemas.choices.set(file, SchemaChoice(packageJson(schemas)))

    fun chooseNotAvailable(
        schemas: JsonSchemas,
        file: Path,
    ) = schemas.choices.set(file, SchemaChoice(notAvailable))

    /** Writes [name] below [folder] as a schema with [json] as its text; returns its path. */
    fun schemaFile(
        folder: Path,
        name: String,
        json: String,
    ): Path = folder.resolve(name).also { it.writeText(json) }

    /** A catalog entry that is not bundled, on a SchemaStore address without a query. */
    fun notBundled(schemas: JsonSchemas): SchemaRef = notBundled(schemas.catalog)

    /** A catalog entry that is not bundled, on a SchemaStore address without a query. */
    fun notBundled(catalog: SchemaCatalog): SchemaRef =
        catalog.entries().first {
            it.source == SchemaOrigin.NOT_AVAILABLE &&
                it.url!!.matches(Regex("https://(www|json)\\.schemastore\\.org/[\\w.-]+"))
        }

    /**
     * Puts [text] into the download cache [cacheDir] as the schema of [ref], in the layout json-schema writes
     * (`index.json` and `files/<sha256>.json`), as if the user had downloaded it.
     */
    fun installDownloaded(
        cacheDir: Path,
        ref: SchemaRef,
        text: String,
    ) {
        val bytes = text.toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        cacheDir
            .resolve("files")
            .createDirectories()
            .resolve("$sha.json")
            .writeText(text)
        val url = ref.url!!.replace("://json.schemastore.org", "://www.schemastore.org")
        cacheDir.resolve("index.json").writeText(
            """{"version":1,"entries":[{"url":"$url","file":"$sha.json","fetched":"2026-01-01T00:00:00Z",""" +
                """"sha256":"$sha","bytes":${bytes.size},"root":true}]}""",
        )
    }
}
