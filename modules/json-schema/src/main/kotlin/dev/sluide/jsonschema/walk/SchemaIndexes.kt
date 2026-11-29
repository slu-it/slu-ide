package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import java.util.WeakHashMap

/**
 * The [SchemaIndex] of a schema, built once and kept per store and `ref.id` in a small LRU. The text is read on every
 * call (cheap) and an index is reused only while it equals the text it was built from, so an update of a downloaded
 * schema shows at once. Thread-safe.
 */
internal object SchemaIndexes {
    private const val CAPACITY = 12

    private class Entry(
        val text: String,
        val index: SchemaIndex,
    )

    private val lock = Any()

    // Per store (SchemaStore has identity equality; a dropped store drops its entries), least recently used last.
    private val cache = WeakHashMap<SchemaStore, LinkedHashMap<String, Entry>>()

    // Call under the lock: the entry, moved to the most recently used end.
    private fun touch(
        store: SchemaStore,
        id: String,
    ): Entry? {
        val entries = cache[store] ?: return null
        return entries.remove(id)?.also { entries[id] = it }
    }

    fun of(
        store: SchemaStore,
        ref: SchemaRef,
    ): SchemaIndex? {
        val text = store.text(ref) ?: return null
        synchronized(lock) { touch(store, ref.id)?.takeIf { it.text == text }?.let { return it.index } }
        val index = SchemaIndex.of(store, ref.url ?: ref.id, text) ?: return null
        synchronized(lock) {
            val entries = cache.getOrPut(store) { LinkedHashMap() }
            entries[ref.id] = Entry(text, index)
            if (entries.size > CAPACITY) entries.remove(entries.keys.first())
        }
        return index
    }
}
