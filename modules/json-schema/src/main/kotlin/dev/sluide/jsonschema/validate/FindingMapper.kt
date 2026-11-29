package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonyaml.JsonArray
import dev.sluide.jsonyaml.JsonMember
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.PathSegment
import tools.jackson.databind.JsonNode

/** Turns the errors that are left into findings: the range in the text, the path and the message in our words. */
internal class FindingMapper(
    private val root: JsonValue,
) {
    // Where an error points in our tree: the value, its path and, for an object, the member lookup.
    private class Place(
        val value: JsonValue,
        val path: List<PathSegment>,
    )

    fun map(errors: List<RawError>): List<SchemaFinding> {
        val findings = mutableListOf<SchemaFinding>()
        val required = linkedMapOf<List<String>, MutableList<String>>()
        for (error in errors) {
            if (error.keyword == "required") {
                required.getOrPut(error.loc) { mutableListOf() }.let { names ->
                    error.property?.takeIf { it !in names }?.let(names::add)
                }
            } else {
                findings += finding(error) ?: continue
            }
        }
        for ((loc, names) in required) {
            val place = resolve(loc) ?: continue
            val text =
                if (names.size ==
                    1
                ) {
                    "Missing required key: ${names[0]}"
                } else {
                    "Missing required keys: ${names.joinToString()}"
                }
            findings +=
                SchemaFinding(place.value.start, place.value.start + 1, text, "required", place.path, names.toList())
        }
        return findings
    }

    private fun finding(error: RawError): SchemaFinding? {
        val place = resolve(error.loc) ?: return null
        val member =
            error.property?.takeIf { error.keyword in RawError.UNKNOWN_KEYS }?.let { key ->
                memberOf(place.value, key)
            }
        val message = Messages.of(error)
        return if (member != null) {
            SchemaFinding(member.keyStart, member.keyEnd, message, error.keyword, place.path, null)
        } else {
            SchemaFinding(place.value.start, place.value.end, message, error.keyword, place.path, null)
        }
    }

    private fun memberOf(
        value: JsonValue,
        key: String,
    ): JsonMember? = (value as? JsonObject)?.members?.lastOrNull { it.key == key }

    private fun resolve(loc: List<String>): Place? {
        var value = root
        val path = ArrayList<PathSegment>(loc.size)
        for (step in loc) {
            value =
                when (val current = value) {
                    is JsonObject -> {
                        path += PathSegment.Key(step)
                        current.members.lastOrNull { it.key == step }?.value ?: return null
                    }

                    is JsonArray -> {
                        val index = step.toIntOrNull() ?: return null
                        path += PathSegment.Index(index)
                        current.items.getOrNull(index) ?: return null
                    }

                    else -> {
                        return null
                    }
                }
        }
        return Place(value, path)
    }
}

/** The message of an error in our words; the library's, cut at 200 characters, for the keywords not listed. */
internal object Messages {
    private const val MAX_LENGTH = 200
    private const val MAX_VALUES = 10
    private const val MAX_PATTERN = 100

    fun of(error: RawError): String {
        if (error.summary) return "Does not match any of the allowed forms"
        val schema = error.schemaNode
        return when (error.keyword) {
            "type" -> {
                typeMessage(error)
            }

            "enum" -> {
                schema?.let { "Expected one of: " + values(it) }
            }

            "const" -> {
                schema?.let { "Expected " + display(it) }
            }

            "additionalProperties", "unevaluatedProperties" -> {
                error.property?.let { "Unknown key '$it'" }
            }

            "minimum" -> {
                schema?.let { "Expected at least $it" }
            }

            "maximum" -> {
                schema?.let { "Expected at most $it" }
            }

            "exclusiveMinimum" -> {
                schema?.let { "Expected more than $it" }
            }

            "exclusiveMaximum" -> {
                schema?.let { "Expected less than $it" }
            }

            "minLength" -> {
                schema?.let { "Expected at least ${count(it, "character")}" }
            }

            "maxLength" -> {
                schema?.let { "Expected at most ${count(it, "character")}" }
            }

            "minItems" -> {
                schema?.let { "Expected at least ${count(it, "item")}" }
            }

            "maxItems" -> {
                schema?.let { "Expected at most ${count(it, "item")}" }
            }

            "minProperties" -> {
                schema?.let { "Expected at least ${count(it, "property", "properties")}" }
            }

            "maxProperties" -> {
                schema?.let { "Expected at most ${count(it, "property", "properties")}" }
            }

            "pattern" -> {
                schema?.takeIf { it.isString }?.let {
                    "Does not match the pattern " +
                        cut(
                            it.stringValue(),
                            MAX_PATTERN,
                        )
                }
            }

            else -> {
                null
            }
        } ?: error.libraryMessage().let { if (it.length <= MAX_LENGTH) it else it.take(MAX_LENGTH - 1) + "…" }
    }

    private fun cut(
        text: String,
        max: Int,
    ) = if (text.length <= max) text else text.take(max) + "…"

    private fun count(
        node: JsonNode,
        singular: String,
        plural: String = singular + "s",
    ) = "$node ${if (node.toString() == "1") singular else plural}"

    private fun values(array: JsonNode): String {
        val shown =
            array
                .values()
                .asSequence()
                .take(MAX_VALUES)
                .joinToString(", ") { display(it) }
        return if (array.size() > MAX_VALUES) "$shown, …" else shown
    }

    private fun display(node: JsonNode) = if (node.isString) node.stringValue() else node.toString()

    private fun typeMessage(error: RawError): String? {
        val expected = error.schemaNode ?: return null
        val found = error.instanceNode ?: return null
        val names =
            (if (expected.isArray) expected.values().toList() else listOf(expected))
                .filter {
                    it.isString
                }.map { it.stringValue() }
        if (names.isEmpty()) return null
        return "Expected ${names.joinToString(" or ") { article(it) }}, found ${article(typeOf(found))}"
    }

    private fun typeOf(node: JsonNode) =
        when {
            node.isObject -> "object"
            node.isArray -> "array"
            node.isString -> "string"
            node.isBoolean -> "boolean"
            node.isNull -> "null"
            node.isIntegralNumber -> "integer"
            else -> "number"
        }

    private fun article(type: String) =
        when (type) {
            "null" -> "null"
            "object", "array", "integer" -> "an $type"
            else -> "a $type"
        }
}
