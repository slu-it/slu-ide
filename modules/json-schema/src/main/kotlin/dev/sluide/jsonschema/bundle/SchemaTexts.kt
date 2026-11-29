package dev.sluide.jsonschema.bundle

import dev.sluide.jsonschema.match.SchemaUris
import dev.sluide.jsonschema.store.CacheIndex

/**
 * The text of a schema by absolute address: the bundle first, then the cache of downloaded schemas, else null. Never
 * touches the network; what is not here is [dev.sluide.jsonschema.SchemaStore.download]'s business.
 */
internal class SchemaTexts(
    private val bundle: Bundle,
    private val cache: CacheIndex,
) {
    /** The text for [uri] (any spelling of an address, or a `urn:sluide:k8s:` kind), or null. */
    fun read(uri: String): String? {
        bundle.textFor(uri)?.let { return it }
        val normalized = SchemaUris.normalize(uri) ?: return null
        return cache.readText(normalized)
    }
}
