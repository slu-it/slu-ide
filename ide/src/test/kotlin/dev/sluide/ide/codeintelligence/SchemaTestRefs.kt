package dev.sluide.ide.codeintelligence

import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import java.nio.file.Path
import kotlin.io.path.writeText

/** Refs and schema files the schema source tests choose for a file, to decide the schema by the choice alone. */
internal object SchemaTestRefs {
    /** Known by address, not here: no source may use it. */
    val notAvailable = SchemaRef("remote:x", "Remote X", "https://example.invalid/s.json", SchemaOrigin.NOT_AVAILABLE)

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
}
