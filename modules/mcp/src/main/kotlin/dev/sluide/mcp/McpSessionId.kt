package dev.sluide.mcp

import java.util.UUID

/** One agent session that may call the Thoreau MCP server, e.g. a Docker Sandbox terminal tab (ADR 0220). */
@JvmInline
value class McpSessionId(
    val value: String,
) {
    companion object {
        /** A fresh id, different from every other. */
        fun random(): McpSessionId = McpSessionId(UUID.randomUUID().toString())
    }
}
