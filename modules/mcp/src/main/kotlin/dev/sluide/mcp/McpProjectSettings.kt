package dev.sluide.mcp

import dev.sluide.projectdata.ProjectDataStore
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.nio.file.Path

/** The field of a project's data that holds its [McpSettings] (a JSON object). */
private const val MCP_FIELD = "mcp"
private const val PORT_FIELD = "port"
private const val ENABLED_FIELD = "enabled"

/** The ports a user may choose; a stored port outside them is ignored. */
internal val USER_PORTS = 1024..65535

/** The Thoreau MCP settings of a project: its [port] (`null`: none yet, picked automatically) and switch. */
internal data class McpSettings(
    val port: Int? = null,
    val enabled: Boolean = true,
)

/**
 * The [McpSettings] of every project, in the `mcp` field of its project data, e.g. `{"port": 28712, "enabled": false}`.
 * Only values that differ from the defaults are written, the fields this code does not know are kept, and unusable
 * values count as the defaults. Plain text; the session tokens are never stored.
 */
internal class McpProjectSettings(
    private val store: ProjectDataStore,
) {
    fun read(folder: Path): McpSettings = parse(store.read(folder))

    /** Stores [settings] for the project in [folder]; `false` if they could not be saved (the store logs why). */
    fun write(
        folder: Path,
        settings: McpSettings,
    ): Boolean =
        store.update(folder) { data ->
            val node = data.get(MCP_FIELD) as? ObjectNode ?: data.objectNode()
            val port = settings.port
            if (port == null) node.remove(PORT_FIELD) else node.put(PORT_FIELD, port)
            if (settings.enabled) node.remove(ENABLED_FIELD) else node.put(ENABLED_FIELD, false)
            if (node.isEmpty) data.remove(MCP_FIELD) else data.set(MCP_FIELD, node)
        }

    /** The ports stored by every remembered project but the one in [folder]. */
    fun portsOfOthers(folder: Path): Set<Int> {
        val own = folder.toAbsolutePath().normalize()
        return store
            .projects()
            .filter { it.folder != own }
            .mapNotNullTo(mutableSetOf()) { parse(it.data).port }
    }

    private fun parse(data: ObjectNode?): McpSettings {
        val node = data?.get(MCP_FIELD)
        val port: JsonNode? = node?.get(PORT_FIELD)
        return McpSettings(
            port = port?.takeIf { it.isInt }?.intValue()?.takeIf { it in USER_PORTS },
            enabled = node?.get(ENABLED_FIELD)?.takeIf { it.isBoolean }?.booleanValue() ?: true,
        )
    }
}
