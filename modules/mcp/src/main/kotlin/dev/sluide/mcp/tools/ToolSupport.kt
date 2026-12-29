package dev.sluide.mcp.tools

import dev.sluide.mcp.McpToolResult
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.util.concurrent.TimeoutException

private val mapper: JsonMapper = JsonMapper.builder().build()

/**
 * Characters of an agent's text that the user would not see, or that reorder what is seen: C0 controls but tab and
 * newline, DEL, C1, the bidirectional marks, overrides and isolates, and the zero-width characters.
 */
internal val HIDDEN_CHARACTERS =
    Regex("[\\x00-\\x08\\x0B-\\x1F\\x7F-\\x9F\\u061C\\u200B-\\u200F\\u202A-\\u202E\\u2060\\u2066-\\u2069\\uFEFF]")

/** The object schema of a tool's arguments: [properties] are the members of its `properties` object, as JSON. */
internal fun argumentsSchema(
    required: List<String>,
    properties: String,
): ObjectNode {
    val schema = mapper.createObjectNode().put("type", "object").put("additionalProperties", false)
    schema.set("properties", mapper.readTree("{$properties}"))
    val names = schema.putArray("required")
    required.forEach { names.add(it) }
    return schema
}

/** The string argument [name], `null` when it is missing or no string. */
internal fun JsonNode.string(name: String): String? = path(name).stringValue(null)

internal fun refused(text: String): McpToolResult = McpToolResult(text, isError = true)

/** The result of [call] to [McpActions], or the error result when the IDE did not answer in time. */
internal fun answeredInTime(call: () -> McpToolResult): McpToolResult =
    try {
        call()
    } catch (_: TimeoutException) {
        refused("Thoreau did not respond in time.")
    }
