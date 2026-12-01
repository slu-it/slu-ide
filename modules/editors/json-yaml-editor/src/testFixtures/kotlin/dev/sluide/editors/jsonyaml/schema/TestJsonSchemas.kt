package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.jsonyaml.sources.jsonFormatSource
import dev.sluide.editors.jsonyaml.sources.yamlFormatSource
import dev.sluide.jsonschema.DownloadResult
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.projectdata.ProjectDataStore
import javafx.stage.Window

/*
 * What the wiring tests of other modules need of the module's internals: the factories and getters below. The classes
 * themselves stay internal (ADR 0203, "Module API").
 */

/** [JsonSchemas] with the choices kept in memory, for the tests of the windows and the sources. */
fun testJsonSchemas(
    store: SchemaStore,
    copies: SchemaCopies,
): JsonSchemas = JsonSchemas(store, copies)

/** [JsonSchemas] with every seam given: the downloads and the update of the downloaded schemas are [download] and [update]. */
fun testJsonSchemas(
    store: SchemaStore,
    catalog: SchemaCatalog,
    choices: SchemaChoices,
    copies: SchemaCopies,
    update: (() -> Boolean) -> DownloadResult = store::updateAll,
    download: (SchemaRef, () -> Boolean) -> DownloadResult,
): JsonSchemas = JsonSchemas(store, catalog, choices, copies, update, download)

/** Choices kept in memory for the run. */
fun testInMemorySchemaChoices(): SchemaChoices = InMemorySchemaChoices()

/** The choices of the app: kept in the project data of the project of a file. */
fun testProjectSchemaChoices(
    projectData: ProjectDataStore,
    catalog: SchemaCatalog,
): SchemaChoices = ProjectSchemaChoices(projectData, catalog)

/** How many windows wait for a choice to change. */
val JsonSchemas.testChoiceListeners: Int get() = choiceListeners

/** How many windows wait for a download to end. */
val JsonSchemas.testDownloadListeners: Int get() = downloadListeners

/** The format source of JSON editors. */
val testJsonFormatSource: FormatSource get() = jsonFormatSource

/** The format source of YAML editors. */
val testYamlFormatSource: FormatSource get() = yamlFormatSource

/** Replaces how the message of a finished update shows (the real one is an `Alert`, which blocks). */
var SchemaUpdates.testShowResult: (Window?, String) -> Unit
    get() = showResult
    set(value) {
        showResult = value
    }
