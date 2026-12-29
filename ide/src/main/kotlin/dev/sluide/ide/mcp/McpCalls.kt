package dev.sluide.ide.mcp

import dev.sluide.dockersandbox.SessionAddition
import dev.sluide.editors.area.EditorTab
import dev.sluide.editors.core.TextRange
import dev.sluide.mcp.McpSessionGrant
import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.tools.McpActions
import dev.sluide.mcp.tools.McpRange
import dev.sluide.scratches.ScratchFiles
import dev.sluide.scratches.safeBaseName
import javafx.application.Platform
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The private variable that holds a session's `--mcp-config` JSON with its token (ADR 0120, 0220). */
private const val CONFIG_VARIABLE = "SLUIDE_MCP_CONFIG"

/** The folder below the scratches folder that the agents' scratch files go into. */
private const val AGENTS_FOLDER = "from-agents"

/**
 * Runs work on the FX thread for a request thread and waits for it, at most [timeout]. Never call [call] on the FX
 * thread. Queued work does not start:
 * - after [close] returned: the guarantee for a closing window, as both happen on the FX thread;
 * - after the waiting thread gave the work up, because [timeout] passed or it was interrupted (the server stops). It
 *   does so only once it wakes up, so until then the work may still start.
 *
 * Work that has started runs to its end.
 */
internal class FxHop(
    private val timeout: Duration = 10.seconds,
    private val runLater: (Runnable) -> Unit = Platform::runLater,
) {
    /** FX thread only, like the queued work that reads it. */
    private var closed = false

    /** FX thread: the window closes, no queued work starts anymore. A request thread still waiting times out. */
    fun close() {
        closed = true
    }

    /**
     * What [work] returns or throws on the FX thread; [TimeoutException] when it did not answer in time,
     * [InterruptedException] when the wait was interrupted, with the thread's interrupt flag still set.
     */
    fun <T> call(work: () -> T): T {
        check(!Platform.isFxApplicationThread()) { "An FX hop on the FX thread would wait for itself" }
        val result = CompletableFuture<T>()
        runLater {
            if (closed || result.isCancelled) return@runLater
            try {
                result.complete(work())
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
        try {
            return result.get(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: TimeoutException) {
            result.cancel(false)
            throw e
        } catch (e: InterruptedException) {
            result.cancel(false)
            Thread.currentThread().interrupt()
            throw e
        }
    }
}

/** What the tools do with the window; every method is called on the FX thread. */
internal interface McpUi {
    /** Shows [file] beside the session [caller], revealing [range]; `false` when it cannot be shown. */
    fun openBeside(
        file: Path,
        range: McpRange?,
        caller: McpSessionId,
    ): Boolean

    /**
     * Shows the new scratch [file] beside the session [caller]. The explorer does not reveal it: its selection would
     * move under the user.
     */
    fun showScratch(
        file: Path,
        caller: McpSessionId,
    )

    /** Tells the user [message] of the session [caller]. */
    fun notice(
        message: String,
        caller: McpSessionId,
    )
}

/**
 * The tools' [McpActions]: called on the server's request threads, where the scratch is written; what touches the
 * window hops to the FX thread. The agents' scratches go into the `from-agents` folder of [scratchFiles], which
 * numbers a name that is taken.
 */
internal class HoppingMcpActions(
    private val hop: FxHop,
    scratchFiles: ScratchFiles,
    private val ui: McpUi,
) : McpActions {
    private val agentScratches = ScratchFiles(scratchFiles.folder.resolve(AGENTS_FOLDER))

    override fun openFile(
        file: Path,
        range: McpRange?,
        caller: McpSessionId,
    ): Boolean = hop.call { ui.openBeside(file, range, caller) }

    override fun createScratch(
        baseName: String,
        extension: String,
        content: String,
        caller: McpSessionId,
    ): String {
        val file = agentScratches.create(safeBaseName(baseName), extension, content)
        hop.call { ui.showScratch(file, caller) }
        return file.fileName.toString()
    }

    override fun notify(
        message: String,
        caller: McpSessionId,
    ) = hop.call { ui.notice(message, caller) }
}

/** Whether to show on the right what is to be beside the session's tab: away from it, on the right without one. */
internal fun openOnRight(sessionTabOnRight: Boolean?): Boolean = sessionTabOnRight != true

/** Both are 0-based with columns in UTF-16 units. */
internal fun McpRange.toTextRange(): TextRange = TextRange(startLine, startColumn, endLine, endColumn)

/**
 * What a session with the [grant] gets. The command opens the port for the sandbox first, then passes the server to
 * the agent. The token is only in the environment: the tab's tooltip shows the command.
 */
internal fun mcpSessionAddition(
    grant: McpSessionGrant,
    started: (EditorTab) -> Unit,
    ended: () -> Unit,
): SessionAddition =
    SessionAddition(
        prefix = "sbx policy allow network localhost:${grant.port} >/dev/null 2>&1; ",
        argumentsSuffix = " -- --mcp-config \"\$$CONFIG_VARIABLE\"",
        environment = mapOf(CONFIG_VARIABLE to grant.configJson),
        started = started,
        ended = ended,
    )
