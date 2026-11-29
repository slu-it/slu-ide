package dev.sluide.jsonschema

import dev.sluide.jsonschema.bundle.Bundle
import dev.sluide.jsonschema.match.GlobSet
import dev.sluide.jsonschema.match.SchemaUris
import tools.jackson.databind.json.JsonMapper

/** One entry of the SchemaStore catalog: [ref] with the entry's description and `fileMatch` globs. */
internal class CatalogEntry(
    val ref: SchemaRef,
    val description: String?,
    val fileMatch: List<String>,
)

/**
 * The SchemaStore catalog of the bundle (all entries of the pinned `catalog.json`, bundled or not) and the bundled
 * Kubernetes kinds. A ref's [SchemaRef.source] is [SchemaOrigin.BUNDLED] or [SchemaOrigin.NOT_AVAILABLE] here; the
 * cache is the [SchemaStore]'s business.
 */
class SchemaCatalog internal constructor(
    private val bundle: Bundle,
) {
    constructor() : this(Bundle.default)

    private class Item(
        val entry: CatalogEntry,
        val normalizedUrl: String?,
        val globs: GlobSet,
    ) {
        val ref: SchemaRef get() = entry.ref
    }

    private val items: List<Item> by lazy {
        val catalog = bundle.read(Bundle.CATALOG)?.let { JsonMapper().readTree(it) } ?: error("no ${Bundle.CATALOG}")
        catalog.get("schemas").values().mapNotNull { node ->
            val name = node.get("name").stringValue()
            val url = node.get("url").stringValue()
            val fileMatch =
                node
                    .get("fileMatch")
                    ?.values()
                    .orEmpty()
                    .map { it.stringValue() }
            // An address into a file (`…#/$defs/x`) is not the whole file: validation and hover work on whole files,
            // so such an entry is left out until pointers are supported.
            if (url.substringAfter('#', "").isNotEmpty()) return@mapNotNull null
            val bundled = bundle.schemaFor(url) != null
            val source = if (bundled) SchemaOrigin.BUNDLED else SchemaOrigin.NOT_AVAILABLE
            val ref = SchemaRef("catalog:$name", name, url, source)
            val description = node.get("description")?.takeIf { it.isString }?.stringValue()
            Item(
                CatalogEntry(ref, description, fileMatch),
                SchemaUris.normalize(url),
                GlobSet(fileMatch),
            )
        }
    }

    private val byName: Map<String, Item> by lazy { items.associateBy { it.entry.ref.name } }

    private val byUrl: Map<String, Item> by lazy {
        buildMap { items.forEach { item -> item.normalizedUrl?.let { putIfAbsent(it, item) } } }
    }

    private val kinds: List<SchemaRef> by lazy {
        bundle.kubernetes
            .map { SchemaRef(it.uri, "${it.kind} (${it.apiVersion})", null, SchemaOrigin.BUNDLED) }
            .sortedBy { it.name }
    }

    /** All catalog entries in catalog order, except those whose address points into a file (a fragment). */
    fun entries(): List<SchemaRef> = items.map { it.entry.ref }

    /** The same entries with description and `fileMatch`. */
    internal fun catalogEntries(): List<CatalogEntry> = items.map { it.entry }

    /** The bundled Kubernetes kinds, named like `Deployment (apps/v1)`. */
    fun kubernetesKinds(): List<SchemaRef> = kinds

    /**
     * The ref for a schema address (normalized https): the bundled schema (as its catalog entry when one names that
     * address), the catalog entry with that address, or a bare ref.
     */
    internal fun refForUrl(url: String): SchemaRef {
        val normalized = SchemaUris.normalize(url) ?: url
        val bundled = bundle.schemaFor(normalized)
        if (bundled != null) {
            val named = bundled.catalogNames.mapNotNull(byName::get)
            val item = named.firstOrNull { it.normalizedUrl == normalized } ?: named.firstOrNull()
            return item?.let { it.ref.copy(source = SchemaOrigin.BUNDLED) } ?: bare(normalized, SchemaOrigin.BUNDLED)
        }
        return byUrl[normalized]?.ref ?: bare(normalized, SchemaOrigin.NOT_AVAILABLE)
    }

    internal fun kubernetes(
        apiVersion: String,
        kind: String,
    ): SchemaRef? {
        val schema = bundle.kubernetesFor(apiVersion, kind) ?: return null
        return kinds.first { it.id == schema.uri }
    }

    /** The first catalog entry (catalog order) whose `fileMatch` globs match [path]. */
    internal fun forPath(path: String): SchemaRef? = items.firstOrNull { it.globs.matches(path) }?.ref

    private fun bare(
        url: String,
        source: SchemaOrigin,
    ): SchemaRef {
        // The name is shown to the user: neither the query, the fragment nor credentials may get into it.
        val rest = url.substringAfter("://").substringBefore('#').substringBefore('?')
        val path = rest.substringAfter('/', "").trimEnd('/')
        val host = rest.substringBefore('/').substringAfterLast('@')
        val name = path.substringAfterLast('/').ifEmpty { host }
        return SchemaRef(url, name, url, source)
    }
}
