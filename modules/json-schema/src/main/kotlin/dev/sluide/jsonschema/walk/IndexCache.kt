package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.match.LocalSchemas
import dev.sluide.jsonschema.validate.Lru

/**
 * The [SchemaIndex]es of one [SchemaStore] (it holds its cache), at most [CAPACITY] of them, least recently used out
 * first. An index is keyed by the schema's id and the store's generation, which every successful download or update
 * raises, so a changed text, or a part that was missing and is cached now, makes the next call build a new index (the
 * parts an index loads lazily, and the references that failed, sit inside it). A local file adds its modification time
 * and size. A hit reads no text. Thread-safe: two threads that miss together both build and the later one stays.
 */
internal class IndexCache {
    private val cache = Lru<SchemaIndex>(CAPACITY)

    /** The index of [ref], or null when its text is not available or is no JSON object. */
    fun of(
        store: SchemaStore,
        ref: SchemaRef,
    ): SchemaIndex? {
        // The generation comes before the text: a commit in between makes the key older than the text, never newer.
        val key = "${ref.id}\u0000${store.generation}\u0000${LocalSchemas.stamp(ref)}"
        cache[key]?.let { return it }
        val text = store.text(ref) ?: return null
        val index = SchemaIndex.of(store, ref.url ?: ref.id, text) ?: return null
        cache[key] = index
        return index
    }

    private companion object {
        const val CAPACITY = 12
    }
}
