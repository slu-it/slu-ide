package dev.sluide.mcp

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode

/**
 * A tool the Thoreau MCP server offers to the agents of its sessions (ADR 0220).
 *
 * [call] runs on the server's request thread, a virtual thread, and may block, for at most 10 s (the wait for the
 * JavaFX thread). A bad argument is a result with [McpToolResult.isError], not an exception: an exception reaches the
 * agent only as a generic error, and the log names the tool and the exception with its message, never the arguments,
 * so an exception's message must not quote argument values either. An Error is answered with HTTP 500.
 */
interface McpTool {
    /** The name the agent calls the tool by, e.g. `open_file` (`mcp__thoreau__open_file` in Claude Code). */
    val name: String

    /** What the tool does, for the agent. */
    val description: String

    /** The JSON Schema of the arguments, an object schema. */
    val inputSchema: ObjectNode

    /** Runs the tool with [arguments], always an object, for the session [caller]. */
    fun call(
        arguments: JsonNode,
        caller: McpSessionId,
    ): McpToolResult
}

/** What a tool call tells the agent: [text], and whether the call failed. */
data class McpToolResult(
    val text: String,
    val isError: Boolean = false,
)
