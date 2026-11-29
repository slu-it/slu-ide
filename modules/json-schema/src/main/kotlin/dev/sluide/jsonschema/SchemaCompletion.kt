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
     * the values of the schemas at the path; at an empty YAML list item (`- ‸`, not in a flow sequence) the keys of
     * the item come first. A missing or unreadable schema gives no items.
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
                val values = CompletionItems.values(scopes, yaml, place.flow)
                // an empty list item (`- `) in a block sequence: the keys of the item stand two columns right of its dash
                val emptyItem = yaml && !place.flow && place.path.lastOrNull() is PathSegment.Index
                if (emptyItem) {
                    CompletionItems.keys(walker, scopes, emptySet(), place.indent + "  ", true, false) + values
                } else {
                    values
                }
            }

            CompletionPlace.Role.KEY -> {
                val keys = CompletionItems.keys(walker, scopes, place.presentKeys, place.indent, yaml, place.flow)
                val scalarItem = place.path.lastOrNull() is PathSegment.Index && place.presentKeys.isEmpty()
                if (scalarItem) keys + CompletionItems.values(scopes, yaml, place.flow) else keys
            }
        }
    }
}
