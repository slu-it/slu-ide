package dev.sluide.mcp.tools

import dev.sluide.mcp.McpSessionId
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList

internal data class Opened(
    val file: Path,
    val range: McpRange?,
    val caller: McpSessionId,
)

internal data class Scratch(
    val baseName: String,
    val extension: String,
    val content: String,
    val caller: McpSessionId,
)

/** Records the calls; throws [failure] instead of answering when set. */
internal class FakeMcpActions(
    private val opens: Boolean = true,
    private val scratchName: String = "draft.md",
    private val failure: Exception? = null,
) : McpActions {
    val opened = CopyOnWriteArrayList<Opened>()
    val scratches = CopyOnWriteArrayList<Scratch>()
    val notices = CopyOnWriteArrayList<Pair<String, McpSessionId>>()

    override fun openFile(
        file: Path,
        range: McpRange?,
        caller: McpSessionId,
    ): Boolean {
        opened += Opened(file, range, caller)
        failure?.let { throw it }
        return opens
    }

    override fun createScratch(
        baseName: String,
        extension: String,
        content: String,
        caller: McpSessionId,
    ): String {
        scratches += Scratch(baseName, extension, content, caller)
        failure?.let { throw it }
        return scratchName
    }

    override fun notify(
        message: String,
        caller: McpSessionId,
    ) {
        notices += message to caller
        failure?.let { throw it }
    }
}
