package dev.sluide.mcp

import dev.sluide.editors.area.EditorTab
import dev.sluide.projectdata.ProjectDataStore
import javafx.beans.property.ReadOnlyStringWrapper
import javafx.beans.value.ObservableValue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

private val log = System.getLogger(ThoreauMcp::class.java.name)
private val mapper = JsonMapper()

private const val DEFAULT_INSTRUCTIONS =
    "Thoreau is the IDE the user works in. Use these tools to show the user something in it."

/** Whether `127.0.0.1:[port]` can be bound now; the server binds there too. */
private fun canBindLoopback(port: Int): Boolean =
    try {
        ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).close()
        true
    } catch (_: IOException) {
        false
    }

/**
 * What a session needs to reach the server: its id, the [port] and the `--mcp-config` JSON with its token. Not a data
 * class: the token must not end up in a log through `toString`.
 */
class McpSessionGrant(
    val session: McpSessionId,
    val port: Int,
    val configJson: String,
)

/**
 * The window's Thoreau MCP server (ADR 0220): started on the project's port right before the first session that wants
 * it, with a token per session, and stopped when the window closes. FX thread, except [tabOf].
 */
@Component
@Scope("window")
class ThoreauMcp internal constructor(
    store: ProjectDataStore,
    private val range: IntRange,
    private val canBind: (Int) -> Boolean = ::canBindLoopback,
) : AutoCloseable {
    @Autowired
    constructor(store: ProjectDataStore) : this(store, McpPorts.RANGE)

    /** The tools the server offers; set by `ide` before the first session. Read on the request threads. */
    @Volatile
    var tools: List<McpTool> = emptyList()

    /**
     * When the agent is to use the tools; set by `ide` before the first session, which the server is started for. At
     * most 4,096 characters: the setter refuses more, so that a session start never fails on them.
     */
    var instructions: String = DEFAULT_INSTRUCTIONS
        set(value) {
            requireShortEnough(value)
            field = value
        }

    private val projectSettings = McpProjectSettings(store)
    private val tokens = McpTokens()

    /** The sessions that have a token. */
    private val sessions = HashSet<McpSessionId>()
    private val tabs = ConcurrentHashMap<McpSessionId, EditorTab>()

    /** `null` while stopped. */
    private var server: McpServer? = null

    /** The project's settings as last read. */
    private var settings = McpSettings()

    /** Why the last session start was unusual; shown instead of the state until the next change. */
    private var notice: String? = null

    /** The reasons for a session without MCP that were logged. */
    private val logged = HashSet<String>()

    private val statusWrapper = ReadOnlyStringWrapper(describe())

    /** What the Project Settings page shows about the server. */
    val status: ObservableValue<String> = statusWrapper.readOnlyProperty

    /**
     * Makes sure the server listens on the port of the project in [folder] and mints a token for a new session;
     * `null` when MCP is off for the project or no port can be bound. Binds before it returns: Claude Code gives up
     * for the whole session when the server is not listening as it starts.
     */
    fun prepareSession(folder: Path): McpSessionGrant? {
        settings = projectSettings.read(folder)
        notice = null
        if (!settings.enabled) {
            logOnce("off", "Thoreau MCP is off for $folder")
            publish()
            return null
        }
        val port = server?.port ?: start(folder)
        if (port == null) {
            publish()
            return null
        }
        val session = McpSessionId.random()
        val token = tokens.mint(session)
        sessions.add(session)
        publish()
        return McpSessionGrant(session, port, configJson(port, token))
    }

    /** Binds the tab [tab] to [session]. */
    fun attach(
        session: McpSessionId,
        tab: EditorTab,
    ) {
        // Not a session that ended already, which nothing would forget again.
        if (session in sessions) tabs[session] = tab
    }

    /** The tab of [session], or `null`; any thread. */
    fun tabOf(session: McpSessionId): EditorTab? = tabs[session]

    /** Revokes the token of [session] and forgets its tab. */
    fun end(session: McpSessionId) {
        tokens.revoke(session)
        sessions.remove(session)
        tabs.remove(session)
        notice = null
        publish()
    }

    /**
     * After the settings of the project in [folder] were applied: with MCP off or another port, the server stops and
     * every token is revoked, so running sessions lose the connection; the next session starts it again.
     */
    fun settingsChanged(folder: Path) {
        settings = projectSettings.read(folder)
        notice = null
        val running = server
        if (running != null && (!settings.enabled || settings.port != running.port)) stop()
        publish()
    }

    /** Shows the state of the project in [folder] in [status]. */
    internal fun showStatus(folder: Path) {
        settings = projectSettings.read(folder)
        publish()
    }

    override fun close() {
        stop()
        publish()
    }

    private fun stop() {
        server?.stop()
        server = null
        tokens.revokeAll()
        sessions.clear()
        tabs.clear()
    }

    /** Starts the server on the stored port, or a picked one; the bound port, `null` if none can be bound. */
    private fun start(folder: Path): Int? {
        val stored = settings.port
        val others by lazy { projectSettings.portsOfOthers(folder) }
        val failed = HashSet<Int>()
        var port = stored ?: McpPorts.pick(range, others, canBind)
        while (port != null) {
            val started = McpServer(port, tokens, { tools }, instructions)
            try {
                started.start()
            } catch (e: IOException) {
                log.log(System.Logger.Level.INFO, "Cannot bind the Thoreau MCP port $port: ${e.message}")
                failed.add(port)
                port = McpPorts.pick(range, others + failed, canBind)
                continue
            }
            server = started
            if (port != stored) {
                remember(folder, port)
                if (stored != null) notice = "Port $stored was in use; now $port"
            }
            return port
        }
        return noPort()
    }

    private fun noPort(): Int? {
        notice = "No free port in ${range.first}–${range.last}"
        logOnce("no port", "No free port in ${range.first}–${range.last}; sessions start without Thoreau MCP")
        return null
    }

    private fun remember(
        folder: Path,
        port: Int,
    ) {
        settings = settings.copy(port = port)
        if (!projectSettings.write(folder, settings)) {
            log.log(System.Logger.Level.WARNING, "Cannot store the Thoreau MCP port $port of $folder")
        }
    }

    private fun logOnce(
        reason: String,
        message: String,
    ) {
        if (logged.add(reason)) log.log(System.Logger.Level.INFO, message)
    }

    private fun publish() {
        statusWrapper.set(notice ?: describe())
    }

    private fun describe(): String {
        val port = server?.port
        if (port != null) {
            val count = sessions.size
            return "Running on 127.0.0.1:$port · $count ${if (count == 1) "session" else "sessions"}"
        }
        if (!settings.enabled) return "Off"
        val stored = settings.port
        val next = if (stored == null) "Port picked automatically" else "Port $stored"
        return "$next · starts with the first Docker Sandbox session"
    }

    private fun configJson(
        port: Int,
        token: String,
    ): String {
        val root = mapper.createObjectNode()
        val server = root.putObject("mcpServers").putObject("thoreau")
        server.put("type", "http").put("url", "http://host.docker.internal:$port/mcp")
        server.putObject("headers").put("Authorization", "Bearer $token")
        return mapper.writeValueAsString(root)
    }
}
