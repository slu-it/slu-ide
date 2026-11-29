package dev.sluide.jsonschema.bundle

import dev.sluide.jsonschema.match.SchemaUris
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.InputStream

/** One schema file of the bundle, as `manifest.json` lists it. */
internal data class BundledSchema(
    val file: String,
    val sha256: String,
    val bytes: Long,
    val draft: String,
    val uris: List<String>,
    val catalogNames: List<String>,
    val fileMatch: List<String>,
    val role: String,
    val source: String,
)

/** One Kubernetes kind of the bundle; [draft] is what to validate it as (the files declare a dialect networknt refuses). */
internal data class KubernetesSchema(
    val file: String,
    val uri: String,
    val sha256: String,
    val bytes: Long,
    val apiVersion: String,
    val kind: String,
    val draft: String,
)

/**
 * The schemas inside the app (resources under `dev/sluide/jsonschema/bundle/`, built by `bundle/update-bundle.py`):
 * the manifest, the pinned SchemaStore catalog and the files. [opener] reads a resource by its path below the bundle
 * folder, null when there is none.
 */
internal class Bundle(
    private val opener: (String) -> InputStream?,
) {
    private val manifest: JsonNode by lazy {
        read(
            MANIFEST,
        )?.let { JsonMapper().readTree(it) } ?: error("no $MANIFEST")
    }

    val schemas: List<BundledSchema> by lazy {
        manifest.get("schemas").values().map { node ->
            BundledSchema(
                file = node.text("file"),
                sha256 = node.text("sha256"),
                bytes = node.get("bytes").asLong(),
                draft = node.text("draft"),
                uris = node.strings("uris"),
                catalogNames = node.strings("catalogNames"),
                fileMatch = node.strings("fileMatch"),
                role = node.text("role"),
                source = node.text("source"),
            )
        }
    }

    val kubernetes: List<KubernetesSchema> by lazy {
        manifest.get("kubernetes").get("files").values().map { node ->
            KubernetesSchema(
                file = node.text("file"),
                uri = node.text("uri"),
                sha256 = node.text("sha256"),
                bytes = node.get("bytes").asLong(),
                apiVersion = node.text("apiVersion"),
                kind = node.text("kind"),
                draft = node.text("draft"),
            )
        }
    }

    private val byUri: Map<String, BundledSchema> by lazy {
        buildMap {
            for (schema in schemas) {
                for (uri in schema.uris) putIfAbsent(SchemaUris.normalize(uri) ?: uri, schema)
            }
        }
    }

    private val kubernetesByUri: Map<String, KubernetesSchema> by lazy { kubernetes.associateBy { it.uri } }

    /** The bundled schema that answers to [uri] (any spelling [SchemaUris.normalize] folds), or null. */
    fun schemaFor(uri: String): BundledSchema? = SchemaUris.normalize(uri)?.let(byUri::get)

    fun kubernetesFor(
        apiVersion: String,
        kind: String,
    ): KubernetesSchema? = kubernetesByUri[kubernetesUri(apiVersion, kind)]

    /** Whether the bundle holds [uri]: a schema under any spelling or a `urn:sluide:k8s:` kind. */
    fun holds(uri: String): Boolean = uri in kubernetesByUri || schemaFor(uri) != null

    /** The text of a bundled file (a schema, a Kubernetes kind or the catalog), null when it is not in the bundle. */
    fun read(file: String): ByteArray? = opener(file)?.use { it.readBytes() }

    /** The text of whatever the bundle holds for [uri]: a schema by any of its spellings or a `urn:sluide:k8s:` kind. */
    fun textFor(uri: String): String? {
        val file = kubernetesByUri[uri]?.file ?: schemaFor(uri)?.file ?: return null
        return read(file)?.decodeToString()
    }

    companion object {
        const val MANIFEST = "manifest.json"
        const val CATALOG = "catalog.json"
        private const val RESOURCE_ROOT = "/dev/sluide/jsonschema/bundle/"

        fun kubernetesUri(
            apiVersion: String,
            kind: String,
        ) = "urn:sluide:k8s:$apiVersion:$kind"

        /** The bundle in the app's resources. */
        val default: Bundle by lazy { Bundle { Bundle::class.java.getResourceAsStream(RESOURCE_ROOT + it) } }

        private fun JsonNode.text(name: String): String = get(name).stringValue()

        private fun JsonNode.strings(name: String): List<String> = get(name).values().map { it.stringValue() }
    }
}
