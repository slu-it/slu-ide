package dev.sluide.jsonschema

import dev.sluide.jsonschema.walk.Literals
import dev.sluide.jsonschema.walk.RequiredLayout
import dev.sluide.jsonschema.walk.SchemaFacts
import dev.sluide.jsonschema.walk.SchemaIndexes
import dev.sluide.jsonschema.walk.SchemaScope
import dev.sluide.jsonschema.walk.SchemaWalker
import dev.sluide.jsonyaml.JsonArray
import dev.sluide.jsonyaml.JsonDocument
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.PathSegment

/** The "Add required keys" quick fix (ADR 0200, "Completion and hover"). */
object RequiredFix {
    /**
     * Edits (sorted by start, never overlapping) that add every key of [missing] that the object at [path] of [doc]
     * does not have yet, in one go, at the end of that object and in its layout; one line per key with a placeholder.
     * Empty when [path] leads to no object or nothing is missing.
     *
     * Placeholder: the schema's `default`, else the first `enum` value, else by the first type `""`, `0`, `false`,
     * `{}`, `[]` or `null`, else `""`. JSON: the object's commas (also a trailing one) and member indentation, or
     * the line's indentation plus one unit (two spaces, a tab after a tab) for an empty one; a one-line object becomes
     * multi-line. YAML block mapping: lines below its last member at the column of its first key; flow mapping
     * (`{a: 1}`): `, key: value` inside the braces. Line breaks follow the text (CRLF stays CRLF).
     */
    fun edits(
        store: SchemaStore,
        ref: SchemaRef,
        text: String,
        yaml: Boolean,
        doc: JsonDocument,
        path: List<PathSegment>,
        missing: List<String>,
    ): List<SchemaEdit> {
        val root = doc.root ?: return emptyList()
        val obj = valueAt(root, path) as? JsonObject ?: return emptyList()
        val present = obj.members.map { it.key }.toSet()
        val keys = missing.distinct().filter { it !in present }
        if (keys.isEmpty()) return emptyList()
        val walker = SchemaWalker(SchemaIndexes.of(store, ref) ?: return emptyList())
        val entries =
            keys.map { key ->
                val scopes = walker.schemasAt(path + PathSegment.Key(key), root)
                val name = if (yaml) Literals.yamlKey(key) else Literals.jsonString(key)
                name + ": " + placeholder(scopes, yaml)
            }
        return when {
            !yaml -> RequiredLayout.json(text, obj, entries)
            text.getOrNull(obj.start) == '{' -> RequiredLayout.yamlFlow(text, obj, entries)
            obj.members.isEmpty() -> emptyList()
            else -> RequiredLayout.yamlBlock(text, obj, entries)
        }
    }

    private fun placeholder(
        scopes: List<SchemaScope>,
        yaml: Boolean,
    ): String {
        SchemaFacts.default(scopes)?.let { return Literals.render(it, yaml) }
        SchemaFacts.allowed(scopes).firstOrNull()?.let { return Literals.render(it.node, yaml) }
        return when (SchemaFacts.types(scopes).firstOrNull()) {
            "integer", "number" -> "0"
            "boolean" -> "false"
            "object" -> "{}"
            "array" -> "[]"
            "null" -> "null"
            else -> "\"\""
        }
    }

    private fun valueAt(
        root: JsonValue,
        path: List<PathSegment>,
    ): JsonValue? =
        path.fold(root as JsonValue?) { node, segment ->
            when {
                segment is PathSegment.Key && node is JsonObject -> {
                    node.members
                        .lastOrNull { it.key == segment.name }
                        ?.value
                }

                segment is PathSegment.Index && node is JsonArray -> {
                    node.items.getOrNull(segment.index)
                }

                else -> {
                    null
                }
            }
        }
}
