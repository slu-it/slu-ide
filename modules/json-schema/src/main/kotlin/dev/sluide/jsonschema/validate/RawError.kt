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
    val summary: Boolean = false,
) {
    /** This error as the summary of a `oneOf`/`anyOf` that no branch explains. */
    fun asSummary() = RawError(loc, eval, keyword, property, libraryMessage, schemaNode, instanceNode, summary = true)

    companion object {
        /** The summary of a `oneOf`/`anyOf` at [loc] with evaluation path [eval], when the library gave no error of its own. */
        fun summaryOf(
            loc: List<String>,
            eval: List<String>,
        ) = RawError(loc, eval, eval.last(), null, { "" }, null, null, summary = true)

        /** Keywords whose error names an unknown key of the object at its location in [property]. */
        val UNKNOWN_KEYS = setOf("additionalProperties", "unevaluatedProperties")

        fun of(error: Error): RawError =
            RawError(
                steps(error.instanceLocation),
                steps(error.evaluationPath),
                error.keyword,
                keyOf(error.details),
                { error.message },
                error.schemaNode,
                error.instanceNode,
            )

        /**
         * The key an error names: the `property` of its details (the library puts the property of an error there,
         * also when the error was given one on its own).
         */
        internal fun keyOf(details: Map<String, Any?>?): String? = details?.get("property")?.toString()

        private fun steps(path: NodePath): List<String> =
            (0 until path.nameCount).map { path.getElement(it).toString() }
    }
}
