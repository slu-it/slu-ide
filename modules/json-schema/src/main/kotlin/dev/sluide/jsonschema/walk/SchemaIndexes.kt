package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore

/** The index of a schema, from the cache its [SchemaStore] holds ([IndexCache]). */
internal object SchemaIndexes {
    fun of(
        store: SchemaStore,
        ref: SchemaRef,
    ): SchemaIndex? = store.indexes.of(store, ref)
}
