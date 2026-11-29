package dev.sluide.jsonschema

import dev.sluide.jsonschema.walk.CompletionItems
import dev.sluide.jsonschema.walk.SchemaIndexes
import dev.sluide.jsonschema.walk.SchemaWalker
import dev.sluide.jsonyaml.CompletionPlace
import dev.sluide.jsonyaml.JsonDocument
import dev.sluide.jsonyaml.PathSegment

/** Completion items from a schema (ADR 0200, "Completion and hover"). */
object SchemaCompletion {
    /**
     * The items at [place], from the schemas of [ref]; [doc] (the tree of the document, null when there is none yet)
     * only narrows `oneOf` branches by a discriminator. Off the FX thread.
     *
     * KEY: the properties of the object at the path; when the place is also the scalar item itself (a KEY place whose
     * path ends in an index and that has no keys yet, `on: [pu‸`), the VALUE items of the item's schema follow. VALUE:
     * the values of the schemas at the path. A missing or unreadable schema gives no items.
     */
    fun items(
        store: SchemaStore,
        ref: SchemaRef,
        doc: JsonDocument?,
        place: CompletionPlace,
        yaml: Boolean,
    ): List<SchemaItem> {
        val walker = SchemaWalker(SchemaIndexes.of(store, ref) ?: return emptyList())
        val scopes = walker.schemasAt(place.path, doc?.root, place.role == CompletionPlace.Role.VALUE)
        return when (place.role) {
            CompletionPlace.Role.VALUE -> {
                CompletionItems.values(scopes, yaml)
            }

            CompletionPlace.Role.KEY -> {
                val keys = CompletionItems.keys(walker, scopes, place.presentKeys, place.indent, yaml)
                val scalarItem = place.path.lastOrNull() is PathSegment.Index && place.presentKeys.isEmpty()
                if (scalarItem) keys + CompletionItems.values(scopes, yaml) else keys
            }
        }
    }
}
