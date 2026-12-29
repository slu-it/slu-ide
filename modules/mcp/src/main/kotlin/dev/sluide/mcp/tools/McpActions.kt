package dev.sluide.mcp.tools

import dev.sluide.mcp.McpSessionId
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.TimeoutException

/**
 * A place in a file: from [startLine] and [startColumn] to [endLine] and [endColumn], all 0-based, in the whole
 * document as the editor shows it, columns in UTF-16 units. An empty range is a position. The two ends may come in
 * either order (the view's `revealRange` swaps them), and values beyond the text are for the view to clamp
 * (ADR 0220).
 */
data class McpRange(
    val startLine: Int,
    val startColumn: Int,
    val endLine: Int,
    val endColumn: Int,
)

/**
 * What the Thoreau MCP tools do in the IDE (ADR 0220). Free of JavaFX: the methods are called on the server's request
 * thread and may block. The implementation hops to the FX thread itself and throws [TimeoutException] when the IDE
 * did not answer within 10 s. `caller` is the session the call came from.
 */
interface McpActions {
    /** Shows [file], at [range] if there is one, without taking the focus; `false` when the IDE cannot show it. */
    @Throws(TimeoutException::class)
    fun openFile(
        file: Path,
        range: McpRange?,
        caller: McpSessionId,
    ): Boolean

    /**
     * Creates a scratch file with [content] and opens it. [baseName] is the agent's: the implementation must also
     * apply `safeBaseName` to it. Returns the created file's bare name, never a path (no `~/.sluide`): the agent
     * gets to read it.
     */
    @Throws(IOException::class, TimeoutException::class)
    fun createScratch(
        baseName: String,
        extension: String,
        content: String,
        caller: McpSessionId,
    ): String

    /** Tells the user [message], which is already cleaned and cut. */
    @Throws(TimeoutException::class)
    fun notify(
        message: String,
        caller: McpSessionId,
    )
}
