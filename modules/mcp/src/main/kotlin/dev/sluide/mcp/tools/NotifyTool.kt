package dev.sluide.mcp.tools

import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.McpTool
import dev.sluide.mcp.McpToolResult
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode

private const val MAX_MESSAGE = 500

/** Matched line by line, without a repeated group, which would overflow the stack on many lines. */
private val WHITESPACE_LINE = Regex("(?md)^\\h+$")
private val EMPTY_LINES = Regex("\n{3,}")

/** `notify`: shows the user a short message from the agent (ADR 0220). */
class NotifyTool(
    private val actions: McpActions,
) : McpTool {
    override val name = "notify"

    override val description =
        "Tells the user something in their IDE, Thoreau. Use it once when a long task is done or when you need the " +
            "user's input. The user sees the message in a notice row, this session's tab is marked, and an operating " +
            "system notification appears if the window is in the background. It never takes the keyboard focus."

    override val inputSchema: ObjectNode =
        argumentsSchema(
            required = listOf("message"),
            properties =
                """
                "message": {"type": "string",
                  "description": "A short plain-text message; it is cut after $MAX_MESSAGE characters."}
                """,
        )

    override fun call(
        arguments: JsonNode,
        caller: McpSessionId,
    ): McpToolResult {
        val message = arguments.string("message")?.let(::cleaned)
        if (message.isNullOrBlank()) return refused("message must be a non-blank string.")
        return answeredInTime {
            actions.notify(cut(message), caller)
            McpToolResult("The user was notified.")
        }
    }

    private fun cleaned(message: String): String =
        message
            .replace(HIDDEN_CHARACTERS, "")
            .replace(WHITESPACE_LINE, "")
            .replace(EMPTY_LINES, "\n\n")

    /** At most [MAX_MESSAGE] characters of [message] and "…" for the rest, never half a surrogate pair. */
    private fun cut(message: String): String {
        if (message.length <= MAX_MESSAGE) return message
        val end = if (message[MAX_MESSAGE - 1].isHighSurrogate()) MAX_MESSAGE - 1 else MAX_MESSAGE
        return message.substring(0, end) + "…"
    }
}
