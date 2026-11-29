package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.SchemaValidation
import dev.sluide.jsonschema.bundle.Bundle
import dev.sluide.jsonschema.store.DownloadLimits
import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonDocument
import dev.sluide.jsonyaml.JsonTrees
import java.io.ByteArrayInputStream
import java.net.http.HttpClient
import java.nio.file.Path

/** Stores, refs and documents for the validation tests. */
internal object SchemaFixtures {
    const val BASE = "https://x.test/"

    /** The real store: the bundled schemas and an empty cache. */
    fun realStore(cache: Path) = SchemaStore(cache)

    val packageJson = bundled("package.json", "https://json.schemastore.org/package.json")
    val workflow = bundled("GitHub Workflow", "https://json.schemastore.org/github-workflow.json")
    val compose =
        bundled(
            "Compose",
            "https://raw.githubusercontent.com/compose-spec/compose-go/master/schema/compose-spec.json",
        )
    val deployment =
        SchemaRef("urn:sluide:k8s:apps/v1:Deployment", "Deployment (apps/v1)", null, SchemaOrigin.BUNDLED)

    fun bundled(
        name: String,
        url: String,
    ) = SchemaRef(url, name, url, SchemaOrigin.BUNDLED)

    /** A store whose whole bundle is [schemas], by file name under [BASE]. */
    fun fakeStore(
        cache: Path,
        schemas: Map<String, String>,
        opened: (String) -> Unit = {},
        client: () -> HttpClient = { HttpClient.newHttpClient() },
    ): SchemaStore {
        val rows =
            schemas.keys.joinToString(",") {
                """{"file":"schemas/$it","sha256":"x","bytes":1,"draft":"draft-07","uris":["$BASE$it"],
                    "catalogNames":[],"fileMatch":[],"role":"root","source":"s"}"""
            }
        val files =
            schemas.mapKeys { "schemas/${it.key}" } +
                (Bundle.MANIFEST to """{"schemas":[$rows],"kubernetes":{"files":[]}}""")
        val bundle =
            Bundle { path ->
                opened(path)
                files[path]?.let { ByteArrayInputStream(it.toByteArray()) }
            }
        return SchemaStore(cache, client, DownloadLimits(), bundle)
    }

    fun fakeRef(file: String) = bundled(file, "$BASE$file")

    fun json(text: String): JsonDocument = JsonTrees.json(text, JsonDialect.STRICT) { false }!!.single()

    fun yaml(text: String): List<JsonDocument> = JsonTrees.yaml(text) { false }!!

    fun check(
        store: SchemaStore,
        ref: SchemaRef,
        doc: JsonDocument,
        text: String,
        cancelled: () -> Boolean = { false },
        yaml: Boolean = false,
    ): List<SchemaFinding> = SchemaValidation.validate(store, ref, doc, text, yaml, cancelled)!!

    /** Validates the JSON [text] against the fake schema [schema]. */
    fun jsonFindings(
        cache: Path,
        schema: String,
        text: String,
    ): List<SchemaFinding> = check(fakeStore(cache, mapOf("s.json" to schema)), fakeRef("s.json"), json(text), text)
}
