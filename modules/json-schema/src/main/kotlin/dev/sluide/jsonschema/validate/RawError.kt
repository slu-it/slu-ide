package dev.sluide.jsonschema.validate

import com.networknt.schema.Error
import com.networknt.schema.path.NodePath
import tools.jackson.databind.JsonNode

/**
 * One error of the library, reduced to what we use: [loc] is the instance location and [eval] the evaluation path
 * (the schema keywords that led to it), both as the names of their steps; [property] names the key of an
 * `additionalProperties`/`unevaluatedProperties` error or the missing key of a `required` one.
 */
internal class RawError(
    val loc: List<String>,
    val eval: List<String>,
    val keyword: String,
    val property: String?,
    val libraryMessage: () -> String,
    val schemaNode: JsonNode?,
    val instanceNode: JsonNode?,
) {
    companion object {
        fun of(error: Error): RawError =
            RawError(
                steps(error.instanceLocation),
                steps(error.evaluationPath),
                error.keyword,
                (error.details?.get("property") ?: error.property)?.toString(),
                { error.message },
                error.schemaNode,
                error.instanceNode,
            )

        private fun steps(path: NodePath): List<String> =
            (0 until path.nameCount).map { path.getElement(it).toString() }
    }
}
