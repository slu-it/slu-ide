package dev.sluide.jsonschema

import dev.sluide.jsonyaml.PathSegment

/**
 * One schema violation: [start]..[end] is the UTF-16 range in the document text to underline, [message] is in our
 * words, [keyword] is the JSON Schema keyword that failed, [path] is the instance path of the value (for an unknown
 * key, of the object that holds it). [missing] lists the required keys of the object at [path] for `required`, else null.
 */
data class SchemaFinding(
    val start: Int,
    val end: Int,
    val message: String,
    val keyword: String,
    val path: List<PathSegment>,
    val missing: List<String>?,
)
