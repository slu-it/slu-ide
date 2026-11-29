package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore

/**
 * The [SchemaIndex] of a schema, built once and kept per store and `ref.id` in a small LRU. The text is read on every
 * call (cheap) and an index is reused only while it equals the text it was built from, so an update of a downloaded
 * schema shows at once. Thread-safe.
 */
internal object SchemaIndexes {
    private const val CAPACITY = 12

    private class Key(
        val store: SchemaStore,
        val id: String,
    ) {
        override fun equals(other: Any?) = other is Key && other.store === store && other.id == id

        override fun hashCode() = System.identityHashCode(store) * 31 + id.hashCode()
    }

    private class Entry(
        val text: String,
        val index: SchemaIndex,
    )

    private val lock = Any()
    private val cache =
        object : LinkedHashMap<Key, Entry>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Entry>) = size > CAPACITY
        }

    fun of(
        store: SchemaStore,
        ref: SchemaRef,
    ): SchemaIndex? {
        val text = store.text(ref) ?: return null
        val key = Key(store, ref.id)
        synchronized(lock) { cache[key]?.takeIf { it.text == text }?.let { return it.index } }
        val index = SchemaIndex.of(store, ref.url ?: ref.id, text) ?: return null
        synchronized(lock) { cache[key] = Entry(text, index) }
        return index
    }
}
