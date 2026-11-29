package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaCatalog
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.bundle.Bundle
import dev.sluide.jsonschema.store.DownloadLimits
import dev.sluide.jsonyaml.CompletionPlace
import dev.sluide.jsonyaml.CompletionPlaces
import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonDocument
import dev.sluide.jsonyaml.JsonTrees
import java.io.ByteArrayInputStream
import java.net.http.HttpClient
import java.nio.file.Files
import java.nio.file.Path

/** Stores built from texts by address, and the real bundled schemas by their catalog name. */
internal object FakeSchemas {
    private val dir = Files.createTempDirectory("walk-cache")

    /** A store whose bundle holds [files] (address to text); an address is `https://` or a `urn:` (a Kubernetes kind). */
    fun store(vararg files: Pair<String, String>): SchemaStore = mutableStore(*files).first

    /** Like [store], with the bundle's files by their name (`f0.json`, `f1.json`, ...) that a test may replace. */
    fun mutableStore(vararg files: Pair<String, String>): Pair<SchemaStore, MutableMap<String, String>> =
        build(dir, { error("no network") }, files)

    /** Like [store], over its own cache folder and an HTTP client, so that a test can download into it. */
    fun storeAt(
        cacheDir: Path,
        client: () -> HttpClient,
        vararg files: Pair<String, String>,
    ): SchemaStore = build(cacheDir, client, files).first

    private fun build(
        cacheDir: Path,
        client: () -> HttpClient,
        files: Array<out Pair<String, String>>,
    ): Pair<SchemaStore, MutableMap<String, String>> {
        val rows =
            files.mapIndexedNotNull { i, (uri, _) ->
                """{"file":"f$i.json","sha256":"x","bytes":0,"draft":"draft-07","uris":["$uri"],
                    "catalogNames":[],"fileMatch":[],"role":"root","source":"s"}""".takeUnless {
                    uri.startsWith("urn:")
                }
            }
        val kinds =
            files.mapIndexedNotNull { i, (uri, _) ->
                """{"file":"f$i.json","uri":"$uri","sha256":"x","bytes":0,"apiVersion":"v1","kind":"K$i",
                    "draft":"draft-07"}""".takeIf {
                    uri.startsWith("urn:")
                }
            }
        val all =
            (
                files.mapIndexed { i, (_, text) -> "f$i.json" to text }.toMap() +
                    (
                        Bundle.MANIFEST to
                            """{"schemas":[${rows.joinToString(
                                ",",
                            )}],"kubernetes":{"files":[${kinds.joinToString(",")}]}}"""
                    )
            ).toMutableMap()
        val bundle = Bundle { path -> all[path]?.let { ByteArrayInputStream(it.toByteArray()) } }
        return SchemaStore(cacheDir, client, DownloadLimits(), bundle) to all
    }

    fun ref(uri: String) = SchemaRef(uri, "Fake", uri, SchemaOrigin.BUNDLED)

    /** One schema at `https://x.test/root.json` and its store. */
    fun single(
        schema: String,
        vararg more: Pair<String, String>,
    ): Pair<SchemaStore, SchemaRef> =
        store("https://x.test/root.json" to schema, *more) to ref("https://x.test/root.json")

    val real: SchemaStore by lazy { SchemaStore(dir) }

    fun bundled(name: String): SchemaRef = SchemaCatalog().entries().first { it.name == name }

    fun kind(
        apiVersion: String,
        kind: String,
    ): SchemaRef = SchemaCatalog().kubernetesKinds().first { it.name == "$kind ($apiVersion)" }

    /** The place at the caret marker `‸` of [marked] and the tree of the text without it. */
    class Spot(
        val text: String,
        val place: CompletionPlace,
        val doc: JsonDocument?,
    )

    fun spot(
        marked: String,
        yaml: Boolean,
    ): Spot {
        val caret = marked.indexOf('‸')
        val text = marked.removeRange(caret, caret + 1)
        val place = checkNotNull(CompletionPlaces.at(text, caret, yaml, JsonDialect.JSONC)) { "no place in $marked" }
        val doc =
            (
                if (yaml) {
                    JsonTrees.yaml(
                        text,
                    ) { false }
                } else {
                    JsonTrees.json(text, JsonDialect.JSONC) { false }
                }
            )?.firstOrNull()
        return Spot(text, place, doc)
    }
}

/** Writes JSON with single quotes and `§` for the dollar sign, so that schemas stay short in tests. */
internal fun j(text: String) = text.replace('\'', '"').replace("§", "$")
