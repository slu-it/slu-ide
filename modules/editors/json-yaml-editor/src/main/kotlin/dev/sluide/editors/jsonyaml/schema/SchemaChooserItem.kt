package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.intelligence.SourceChoice
import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef

/** One row of the schema chooser: the schema it sets and the muted text at the right of its name. */
internal data class SchemaChooserItem(
    val ref: SchemaRef,
    val detail: String,
) {
    val choice: SourceChoice get() = SourceChoice(ref.name, detail)
}

/**
 * The rows of Choose Schema… (ADR 0200): the catalog entries that can be read now, bundled or downloaded ([isAvailable]
 * asked for a catalog entry that is not bundled; it shows as [SchemaOrigin.DOWNLOADED]), then the Kubernetes kinds.
 * Each group is sorted by name, ignoring case. Typing filters the rows by their name
 * ([dev.sluide.editors.intelligence.showSourceChooser]).
 */
internal fun schemaChooserItems(
    catalog: SchemaCatalog,
    isAvailable: (SchemaRef) -> Boolean,
): List<SchemaChooserItem> {
    val catalogRows =
        catalog.entries().mapNotNull { ref ->
            when {
                ref.source == SchemaOrigin.BUNDLED -> SchemaChooserItem(ref, "bundled")
                isAvailable(ref) -> SchemaChooserItem(ref.copy(source = SchemaOrigin.DOWNLOADED), "downloaded")
                else -> null
            }
        }
    val kinds = catalog.kubernetesKinds().map { SchemaChooserItem(it, "Kubernetes") }
    return catalogRows.sortedBy { it.ref.name.lowercase() } + kinds.sortedBy { it.ref.name.lowercase() }
}
