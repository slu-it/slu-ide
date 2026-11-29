package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonyaml.JsonArray
import dev.sluide.jsonyaml.JsonMember
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.PathSegment

/**
 * Turns the errors that are left into findings: the range in the text, the path and the message in our words. An
 * error whose location is not in the tree (it should not happen) is dropped.
 */
internal class FindingMapper(
    private val root: JsonValue,
) {
    // Where an error points in our tree: the value and the path of steps to it.
    private class Place(
        val value: JsonValue,
        val path: List<PathSegment>,
    )

    fun map(errors: List<RawError>): List<SchemaFinding> {
        val findings = mutableListOf<SchemaFinding>()
        val required = linkedMapOf<List<String>, MutableSet<String>>()
        for (error in errors) {
            val missing = error.property
            if (error.keyword == "required" && missing != null) {
                required.getOrPut(error.loc) { linkedSetOf() } += missing
            } else {
                findings += finding(error) ?: continue
            }
        }
        for ((loc, names) in required) {
            val place = resolve(loc) ?: continue
            val noun = if (names.size == 1) "key" else "keys"
            val text = "Missing required $noun: ${names.joinToString { Messages.quote(it) }}."
            val start = place.value.start
            findings += SchemaFinding(start, start + 1, text, "required", place.path, names.toList())
        }
        return findings
    }

    private fun finding(error: RawError): SchemaFinding? {
        val place = resolve(error.loc) ?: return null
        val member = if (error.keyword in RawError.UNKNOWN_KEYS) memberOf(place.value, error.property) else null
        val message = Messages.of(error)
        return if (member != null) {
            SchemaFinding(member.keyStart, member.keyEnd, message, error.keyword, place.path, null)
        } else {
            SchemaFinding(place.value.start, place.value.end, message, error.keyword, place.path, null)
        }
    }

    // The last member of [value], when it is an object, that has the name [key].
    private fun memberOf(
        value: JsonValue,
        key: String?,
    ): JsonMember? {
        if (value !is JsonObject) return null
        return value.members.lastOrNull { it.key == key }
    }

    // The value at [loc]: an object step takes the last member of that name (as the library saw it), an array step an
    // index; null when the tree has no such place.
    private fun resolve(loc: List<String>): Place? {
        var value = root
        val path = mutableListOf<PathSegment>()
        for (step in loc) {
            val current = value
            value =
                when (current) {
                    is JsonObject -> {
                        path += PathSegment.Key(step)
                        current.members.lastOrNull { it.key == step }?.value
                    }

                    is JsonArray -> {
                        val index = step.toIntOrNull()
                        path += PathSegment.Index(index ?: -1)
                        index?.let { current.items.getOrNull(it) }
                    }

                    else -> {
                        null
                    }
                } ?: return null
        }
        return Place(value, path)
    }
}
