package dev.sluide.jsonschema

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
)

/** The outcome of a download or an update; [message] is for the user and names the host, never an address. */
data class DownloadResult(
    val ok: Boolean,
    val message: String,
    val files: Int = 0,
)
