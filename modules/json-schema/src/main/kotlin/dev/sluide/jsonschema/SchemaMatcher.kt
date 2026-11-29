package dev.sluide.jsonschema

import dev.sluide.jsonschema.match.LocalSchemas
import dev.sluide.jsonschema.match.SchemaUris
import dev.sluide.jsonschema.match.SchemaValue
import dev.sluide.jsonschema.match.YamlModelines
import java.nio.file.Path

/**
 * Decides which schema applies to each document of a file (ADR 0200), first match wins: the user's choice, the
 * document's `$schema` key or the YAML modeline, Kubernetes by `apiVersion` + `kind`, then the catalog's `fileMatch`
 * globs (catalog order settles ties). Pure and quick; reads the disk only for a relative `$schema` path.
 */
class SchemaMatcher(
    private val catalog: SchemaCatalog,
    private val store: SchemaStore,
) {
    /**
     * One ref (or null) per entry of [hints], in order. [text] is read for the YAML modeline of each document;
     * [choice] overrides everything, a choice of no schema gives null everywhere. A relative `$schema` path is read
     * only when it names a regular file inside [root] (the project folder), or inside the file's own folder when
     * [root] is null, after symlinks are resolved. Off the FX thread.
     */
    fun match(
        file: Path,
        text: String,
        hints: List<DocumentHints>,
        choice: SchemaChoice?,
        root: Path?,
    ): List<SchemaRef?> {
        if (choice != null) return hints.map { choice.ref?.let(::withCache) }
        val modelines = YamlModelines.scan(text, hints.size - 1)
        val byPath by lazy { catalog.forPath(file.toAbsolutePath().normalize().toString())?.let(::withCache) }
        return hints.mapIndexed { index, hint ->
            fromValue(file, hint.schemaKey, root)
                ?: fromValue(file, YamlModelines.valueFor(modelines, index), root)
                ?: kubernetes(hint)
                ?: byPath
        }
    }

    private fun kubernetes(hint: DocumentHints): SchemaRef? {
        val apiVersion = hint.apiVersion ?: return null
        val kind = hint.kind ?: return null
        return catalog.kubernetes(apiVersion, kind)
    }

    /** The ref a `$schema` or modeline value names, null when it names nothing usable. */
    private fun fromValue(
        file: Path,
        value: String?,
        root: Path?,
    ): SchemaRef? =
        when (val sorted = value?.let(SchemaUris::classify)) {
            null, SchemaValue.Ignored -> {
                null
            }

            is SchemaValue.Relative -> {
                LocalSchemas.refFor(file, sorted.path, root)
            }

            is SchemaValue.Remote -> {
                val ref = catalog.refForUrl(sorted.url)
                // Plain http names only what the bundle holds under it (the meta-schema addresses).
                if (sorted.plainHttp && ref.source != SchemaOrigin.BUNDLED) null else withCache(ref)
            }
        }

    /** A catalog entry stored as not available is downloaded now when the cache holds its file. */
    private fun withCache(ref: SchemaRef): SchemaRef =
        if (ref.source == SchemaOrigin.NOT_AVAILABLE && store.isAvailable(ref)) {
            ref.copy(source = SchemaOrigin.DOWNLOADED)
        } else {
            ref
        }
}
