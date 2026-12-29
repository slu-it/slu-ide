package dev.sluide.mcp

/** Picks the port of a project's Thoreau MCP server (ADR 0220). */
object McpPorts {
    /** Below the ephemeral ports of Linux (32768 and up) and macOS (49152 and up). */
    val RANGE: IntRange = 28700..28799

    /** The first port of [range] that is not in [taken] and that [canBind] accepts, or `null` if there is none. */
    fun pick(
        range: IntRange = RANGE,
        taken: Set<Int>,
        canBind: (Int) -> Boolean,
    ): Int? = range.firstOrNull { it !in taken && canBind(it) }
}
