package dev.sluide.ide.mcp

import dev.sluide.dockersandbox.DockerSandbox
import dev.sluide.dockersandbox.SandboxAction
import dev.sluide.dockersandbox.SessionAddition
import dev.sluide.dockersandbox.SessionSetup
import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.area.EditorTab
import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.ThoreauMcp
import dev.sluide.mcp.tools.CreateScratchTool
import dev.sluide.mcp.tools.McpRange
import dev.sluide.mcp.tools.NotifyTool
import dev.sluide.mcp.tools.OpenFileTool
import dev.sluide.mcp.tools.THOREAU_MCP_INSTRUCTIONS
import dev.sluide.scratches.ScratchFiles
import javafx.application.Platform
import javafx.stage.Stage
import java.lang.ref.WeakReference
import java.nio.file.Path

/**
 * The window's side of Thoreau MCP (ADR 0220): the server's tools act on this window, and its Docker Sandbox sessions
 * get the server. FX thread; the tools call in from the server's request threads through [HoppingMcpActions].
 * [notify] shows an OS notification: the app's `OsNotifications.send`.
 */
internal class WindowMcp(
    private val thoreauMcp: ThoreauMcp,
    private val dockerSandbox: DockerSandbox,
    private val editorArea: EditorArea,
    private val scratchFiles: ScratchFiles,
    notify: (title: String, message: String, onClick: () -> Unit) -> Unit,
    internal val hop: FxHop = FxHop(),
) : McpUi {
    /** Shows an OS notification; tests replace it. */
    internal var sendOsNotification: (String, String, () -> Unit) -> Unit = notify

    /** Whether the window has the focus; tests replace it. */
    internal var windowFocused: (Stage) -> Boolean = Stage::isFocused

    /** The notice row of the latest message, under the trust bar. */
    val noticeBar = McpNoticeBar(editorArea.tabs, editorArea::select)

    /** FX thread only, like the clicks that read it. */
    private var closed = false

    /** Set by [wire], which also gives the server the tools that lead here. */
    private lateinit var stage: Stage

    /** The window's folder, for the request threads: as the session start was told it. */
    @Volatile
    private var folder: Path? = null

    /** Gives the server its tools and the window's sandbox sessions their addition. */
    fun wire(stage: Stage) {
        this.stage = stage
        val actions = HoppingMcpActions(hop, scratchFiles, this)
        thoreauMcp.instructions = THOREAU_MCP_INSTRUCTIONS
        thoreauMcp.tools =
            listOf(OpenFileTool({ folder }, actions), CreateScratchTool(actions), NotifyTool(actions))
        dockerSandbox.sessionSetup = SessionSetup { _, sessionFolder -> prepare(sessionFolder) }
    }

    /** FX thread, before the window's tabs close: calls and clicks still queued do nothing in the closed window. */
    fun close() {
        closed = true
        hop.close()
    }

    private fun prepare(sessionFolder: Path): SessionAddition? {
        folder = sessionFolder
        val grant = thoreauMcp.prepareSession(sessionFolder) ?: return null
        return mcpSessionAddition(
            grant,
            started = { tab -> thoreauMcp.attach(grant.session, tab) },
            ended = { thoreauMcp.end(grant.session) },
        )
    }

    override fun openBeside(
        file: Path,
        range: McpRange?,
        caller: McpSessionId,
    ): Boolean = editorArea.openFileOnSide(file, rightFor(caller), range?.toTextRange(), sourceOnly = true)

    override fun showScratch(
        file: Path,
        caller: McpSessionId,
    ) {
        editorArea.openFileOnSide(file, rightFor(caller), null, sourceOnly = true)
    }

    override fun notice(
        message: String,
        caller: McpSessionId,
    ) {
        val tab = thoreauMcp.tabOf(caller)
        val name = if (tab == null) SandboxAction.TAB_NAME else tab.title.value
        tab?.let(editorArea::markForAttention)
        noticeBar.display(tab, name, message)
        if (!windowFocused(stage)) {
            // The click must not hold the window strongly: the notifications may keep it after the window closed.
            sendOsNotification("Thoreau: $name", message, clickFor(this, tab))
        }
    }

    /** A click on the OS notification of the session whose tab is [tab] (`null`: it has none). */
    private fun comeForward(tab: EditorTab?) {
        if (closed) return
        stage.isIconified = false
        stage.toFront()
        stage.requestFocus()
        tab?.takeIf { it in editorArea.tabs }?.let(editorArea::select)
    }

    private companion object {
        /**
         * What a click on the notification of [tab] does in [window]. It holds both weakly: the notifications may keep
         * it long after they closed. It comes on any thread, on macOS maybe the FX thread itself: queued, never an
         * [FxHop.call].
         */
        fun clickFor(
            window: WindowMcp,
            tab: EditorTab?,
        ): () -> Unit {
            val weakWindow = WeakReference(window)
            val weakTab = WeakReference(tab)
            return { Platform.runLater { weakWindow.get()?.comeForward(weakTab.get()) } }
        }
    }

    /** Whether to show on the right for the session [caller]. */
    private fun rightFor(caller: McpSessionId): Boolean =
        openOnRight(thoreauMcp.tabOf(caller)?.let(editorArea::isOnRight))
}
