package dev.sluide.jsonschema.validate

/** A thread-safe map of at most [capacity] values; a new value over the limit pushes out the one used longest ago. */
internal class Lru<V : Any>(
    private val capacity: Int,
) {
    // Oldest use first: a hit moves its entry to the end, an insert that overflows drops the first.
    private val entries = LinkedHashMap<String, V>()

    operator fun get(key: String): V? = synchronized(entries) { entries.remove(key)?.also { entries[key] = it } }

    operator fun set(
        key: String,
        value: V,
    ) {
        synchronized(entries) {
            entries.remove(key)
            entries[key] = value
            if (entries.size > capacity) entries.remove(entries.keys.first())
        }
    }
}
