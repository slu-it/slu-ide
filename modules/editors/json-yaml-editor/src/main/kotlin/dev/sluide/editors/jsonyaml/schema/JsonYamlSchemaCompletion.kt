package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.SourceCompletion
import dev.sluide.editors.intelligence.SourceCompletions
import dev.sluide.editors.jsonyaml.sources.YamlCompletionSource
import dev.sluide.jsonschema.SchemaCompletion
import dev.sluide.jsonyaml.CompletionPlaces
import dev.sluide.jsonyaml.isYamlFile
import dev.sluide.jsonyaml.jsonDialectOf
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

/**
 * Completion of JSON editors from the schema of the document at the caret (ADR 0200): keys and enum values. YAML
 * editors get the same through [schemaCompletions] in [YamlCompletionSource].
 * Reads the text and caret on the FX thread, where it is called; the answer comes from a virtual thread. The future
 * always completes normally, with no items on any failure.
 */
internal class JsonYamlSchemaCompletionSource(
    private val schemas: JsonSchemas,
    private val projectFolder: () -> Path?,
) : CompletionSource {
    override val triggerCharacters: List<String> get() = listOf("\"")

    override fun complete(
        editor: ExtensibleCodeEditor,
        caret: Int,
    ): CompletableFuture<SourceCompletions> {
        val file = editor.file.value
        val text = editor.text
        val folder = projectFolder()
        val future = CompletableFuture<SourceCompletions>()
        Thread.startVirtualThread {
            // Whatever the work throws, the popup gets an answer instead of waiting for its timeout.
            val answer =
                try {
                    schemaCompletions(schemas, file, text, caret, folder)
                } catch (_: Throwable) {
                    SourceCompletions(caret, emptyList())
                }
            future.complete(answer)
        }
        return future
    }
}

/** The items at [caret] of [text] of [file], never failing: none for a text over [SCHEMA_TEXT_LIMIT] or without a schema. */
internal fun schemaCompletions(
    schemas: JsonSchemas,
    file: Path,
    text: String,
    caret: Int,
    root: Path?,
): SourceCompletions {
    val none = SourceCompletions(caret, emptyList())
    if (text.length > SCHEMA_TEXT_LIMIT) return none
    return try {
        val yaml = isYamlFile(file)
        val place = CompletionPlaces.at(text, caret, yaml, jsonDialectOf(file)) ?: return none
        // the tree may be empty while typing: the schema is then found from the file alone, and no document narrows it
        val docs = schemaTrees(file, text) { false }
        val refs =
            if (docs.isEmpty()) {
                schemas.schemasWithoutTree(file, text, root)
            } else {
                schemas.schemasFor(file, text, docs, root)
            }
        val ref = refs.getOrNull(place.document) ?: return none
        val doc = docs.getOrNull(place.document)
        val items =
            SchemaCompletion.items(schemas.store, ref, doc, place, yaml).map {
                SourceCompletion(it.label, it.insert, it.detail, it.doc, place.replaceEnd)
            }
        SourceCompletions(place.replaceStart, items)
    } catch (_: Exception) {
        none
    }
}
