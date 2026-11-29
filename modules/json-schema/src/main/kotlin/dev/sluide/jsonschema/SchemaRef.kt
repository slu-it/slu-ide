package dev.sluide.jsonschema

import dev.sluide.jsonschema.store.SchemaDownloader
import dev.sluide.jsonyaml.JsonDocument
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonScalar
import dev.sluide.jsonyaml.ScalarKind

/**
 * A schema as the editors name it. [id] is stable: `catalog:<name>` for a SchemaStore entry, `urn:sluide:k8s:<apiVersion>:<kind>`
 * for a Kubernetes kind, `file:<absolute path>` for a file next to the document, else the address with `https`.
 * [url] is the address the schema lives at (what a download fetches), null for Kubernetes kinds and local files.
 */
data class SchemaRef(
    val id: String,
    val name: String,
    val url: String?,
    val source: SchemaOrigin,
)

/** Where the text of a schema comes from. */
enum class SchemaOrigin {
    /** Inside the app. */
    BUNDLED,

    /** In the cache of explicitly downloaded schemas. */
    DOWNLOADED,

    /** A file on disk that the document names by a relative path. */
    LOCAL_FILE,

    /** Known by address, not bundled and not downloaded: the editor offers the download. */
    NOT_AVAILABLE,
}

/** The user's choice for one file; a null [ref] is "No Schema". */
data class SchemaChoice(
    val ref: SchemaRef?,
)

/** What the matcher needs to know of one document (JSON: one; YAML: one per `---` document). */
data class DocumentHints(
    val schemaKey: String?,
    val apiVersion: String?,
    val kind: String?,
) {
    companion object {
        /**
         * The hints of one document: its root object's `$schema`, `apiVersion` and `kind`, each null where the root is
         * no object, the key is absent or its value is no string (a quoted number is a string, a bare one is not).
         */
        fun of(doc: JsonDocument): DocumentHints {
            val members = (doc.root as? JsonObject)?.members.orEmpty()

            fun text(key: String): String? =
                (members.lastOrNull { it.key == key }?.value as? JsonScalar)
                    ?.takeIf { it.kind == ScalarKind.STRING }
                    ?.text
            return DocumentHints(text("\$schema"), text("apiVersion"), text("kind"))
        }
    }
}

/**
 * The host of this schema's address for messages, never its path, query or credentials; `the server` when it has no
 * address or the address has no host.
 */
val SchemaRef.host: String get() = SchemaDownloader.hostOf(url.orEmpty())

/** The outcome of a download or an update; [message] is for the user and names the host, never an address. */
data class DownloadResult(
    val ok: Boolean,
    val message: String,
    val files: Int = 0,
)
