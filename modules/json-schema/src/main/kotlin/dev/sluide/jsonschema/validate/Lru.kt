package dev.sluide.jsonschema.validate

/**
 * A thread-safe map of at most [capacity] values whose [weigher] weights add up to at most [maxWeight]; a new value
 * over either limit pushes out the ones used longest ago (the newest value always stays, however heavy). Weights are
 * read afresh at every insert, so a value that grew since counts as it is now.
 */
internal class Lru<V : Any>(
    private val capacity: Int,
    private val maxWeight: Long = Long.MAX_VALUE,
    private val weigher: (V) -> Long = { 0L },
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
            while (entries.size > 1 && (entries.size > capacity || entries.values.sumOf(weigher) > maxWeight)) {
                entries.remove(entries.keys.first())
            }
        }
    }
}
