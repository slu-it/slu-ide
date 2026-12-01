package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.intelligence.HoverSource
import dev.sluide.jsonschema.SchemaHover
import java.nio.file.Path

/** The hover of JSON and YAML editors: the schema's documentation of the key or value at the offset (ADR 0200). */
internal class JsonYamlSchemaHover(
    private val schemas: JsonSchemas,
    private val projectFolder: () -> Path?,
) : HoverSource {
    override fun hover(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): String? {
        if (text.length > SCHEMA_TEXT_LIMIT) return null
        val docs = schemaTrees(file, text, cancelled)
        if (docs.isEmpty() || cancelled()) return null
        val index = docs.indexOfLast { it.start <= offset }.coerceAtLeast(0)
        val ref = schemas.schemasFor(file, text, docs, projectFolder())[index] ?: return null
        return SchemaHover.at(schemas.store, ref, docs[index], offset)?.markdown
    }
}
