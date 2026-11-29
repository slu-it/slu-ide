package dev.sluide.jsonschema.walk

import tools.jackson.databind.JsonNode

/**
 * One schema file the walker has read: [uri] is where it was read from, [root] its tree. [legacy] is true for draft-07
 * and older (and a schema without `$schema`), where the siblings of a `$ref` are ignored; 2019-09 and 2020-12 keep them.
 */
internal class SchemaResource(
    val uri: String,
    val root: JsonNode,
) {
    val legacy: Boolean

    init {
        val node = root.get("\$schema")
        val declared = if (node != null && node.isString) node.stringValue() else null
        legacy = declared == null || ("2019-09" !in declared && "2020-12" !in declared)
    }
}

/**
 * A schema node in its context: [base] is the address its relative references resolve against (before the node's own
 * `$id` while it is an input to the walk, effective once it is a result). [annotationOnly] marks the `$ref` node of a
 * draft-07 schema: its title, description and default are read, its structure is not.
 */
internal class SchemaScope(
    val node: JsonNode,
    val base: String,
    val resource: SchemaResource,
    val annotationOnly: Boolean = false,
)
